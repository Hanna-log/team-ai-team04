package dev.teamai;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import jakarta.persistence.EntityManagerFactory;

import com.sun.net.httpserver.HttpServer;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 카드 대화: 자동 항목과 댓글이 시간순으로 섞임, 댓글 권한(쓴 사람만, 팀 키는 읽기만), 다른 팀 제외, 비밀 가리기, @멘션 알림, 조회 쿼리
 * 수 일정, 다음 AI 세션에 넣을 최근 댓글. 디스코드 대신 테스트 안의 가짜 HTTP 서버로 받는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "teamai.digest.scheduler.enabled=false", "teamai.digest.webhook-prefixes=http://127.0.0.1:",
				"teamai.web-url=http://web.test", "teamai.alerts.retry-delays-ms=10,10" })
class CardThreadIntegrationTest {

	static final String SEO_DISCORD = "876543210987654321";

	record Hit(String path, String body) {
	}

	record Member(UUID id, String key) {
	}

	@LocalServerPort
	int port;

	@Autowired
	EntityManagerFactory entityManagerFactory;

	RestClient http;

	HttpServer fake;

	final List<Hit> hits = new CopyOnWriteArrayList<>();

	@BeforeEach
	void setUp() throws Exception {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
		fake = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		fake.createContext("/", ex -> {
			hits.add(new Hit(ex.getRequestURI().getPath(),
					new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
			ex.sendResponseHeaders(204, -1);
			ex.close();
		});
		fake.start();
	}

	@AfterEach
	void tearDown() {
		fake.stop(0);
	}

	@Test
	void threadMixesAutomaticItemsAndCommentsInTimeOrder() {
		TeamInfo.Created team = team("대화팀", "mix");
		Member yejun = member(team, "김예준");
		Member seo = member(team, "박서연");
		Map<?, ?> card = card(team, "로그인 API", yejun);
		String cardId = (String) card.get("id");

		String s = "t-" + UUID.randomUUID();
		event(yejun, Map.of("event", "SessionStart", "sessionId", s, "cardId", cardId));
		event(yejun, Map.of("event", "Stop", "sessionId", s, "changedFiles", List.of("src/auth/Login.java")));
		post("/v1/sessions/" + s + "/summary", yejun.key(), Map.of("summary", "로그인 API 뼈대를 만들었다"));
		event(yejun, Map.of("event", "SessionEnd", "sessionId", s));
		pause();
		Map<?, ?> c = post("/api/cards/" + cardId + "/comments", seo.key(),
				Map.of("body", "줄 하나\n줄 둘 #" + card.get("number") + " 확인 부탁"));
		pause();
		patch("/api/cards/" + cardId + "/status", team.teamKey(), Map.of("status", "IN_REVIEW"));

		List<Map<?, ?>> items = items(team.teamKey(), cardId);
		List<String> kinds = items.stream().map(i -> String.valueOf(i.get("kind"))).toList();
		assertThat(kinds).containsSubsequence("STATUS_CHANGED", "SESSION", "COMMENT", "STATUS_CHANGED");
		// 순서는 실제 시각이지만 다른 팀원 세션의 시각은 날짜만(한국 시간 자정) 나간다.
		assertThat(items.stream().filter(i -> "SESSION".equals(i.get("kind"))).findFirst().orElseThrow().get("at"))
			.asString()
			.endsWith("T15:00:00Z");
		Map<?, ?> comment = items.stream().filter(i -> "COMMENT".equals(i.get("kind"))).findFirst().orElseThrow();
		Map<?, ?> body = (Map<?, ?>) comment.get("comment");
		assertThat(body.get("body")).isEqualTo("줄 하나\n줄 둘 #" + card.get("number") + " 확인 부탁");
		assertThat(body.get("memberName")).isEqualTo("박서연");
		assertThat(body.get("mine")).isEqualTo(false);
		assertThat(body.get("id")).isEqualTo(c.get("id"));
		Map<?, ?> session = items.stream().filter(i -> "SESSION".equals(i.get("kind"))).findFirst().orElseThrow();
		assertThat(((Map<?, ?>) session.get("session")).get("summary")).isEqualTo("로그인 API 뼈대를 만들었다");
	}

	@Test
	void onlyAuthorEditsAndDeletesAndTeamKeyOnlyReads() {
		TeamInfo.Created team = team("권한팀", "perm");
		Member yejun = member(team, "김예준");
		Member seo = member(team, "박서연");
		String cardId = (String) card(team, "권한 카드", yejun).get("id");

		assertThatThrownBy(() -> post("/api/cards/" + cardId + "/comments", team.teamKey(), Map.of("body", "팀 키")))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		Map<?, ?> c = post("/api/cards/" + cardId + "/comments", yejun.key(), Map.of("body", "처음"));
		String id = (String) c.get("id");
		assertThat(c.get("mine")).isEqualTo(true);

		assertThatThrownBy(() -> patch("/api/comments/" + id, seo.key(), Map.of("body", "남이 고침")))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> delete("/api/comments/" + id, team.teamKey()))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> delete("/api/comments/" + id, seo.key()))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> post("/api/cards/" + cardId + "/comments", yejun.key(), Map.of("body", "가".repeat(2001))))
			.isInstanceOf(HttpClientErrorException.BadRequest.class);
		assertThatThrownBy(() -> post("/api/cards/" + cardId + "/comments", yejun.key(), Map.of("body", "  ")))
			.isInstanceOf(HttpClientErrorException.BadRequest.class);

		Map<?, ?> edited = patch("/api/comments/" + id, yejun.key(), Map.of("body", "고침"));
		assertThat(edited.get("body")).isEqualTo("고침");
		assertThat(edited.get("editedAt")).isNotNull();
		delete("/api/comments/" + id, yejun.key());
		assertThat(items(team.teamKey(), cardId)).noneMatch(i -> "COMMENT".equals(i.get("kind")));
	}

	@Test
	void otherTeamsCannotReadOrWriteAndSecretsAreMasked() {
		TeamInfo.Created team = team("비밀팀", "secret");
		Member yejun = member(team, "김예준");
		String cardId = (String) card(team, "비밀 카드", yejun).get("id");
		Map<?, ?> c = post("/api/cards/" + cardId + "/comments", yejun.key(),
				Map.of("body", "키는 ghp_abcdefghijklmnopqrstuvwxyz0123456789AB 예요"));
		assertThat((String) c.get("body")).contains("[REDACTED]").doesNotContain("ghp_abc");

		TeamInfo.Created other = team("남의팀", "other");
		Member outsider = member(other, "남");
		assertThatThrownBy(() -> get("/api/cards/" + cardId + "/thread", other.teamKey()))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> post("/api/cards/" + cardId + "/comments", outsider.key(), Map.of("body", "끼어듦")))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> patch("/api/comments/" + c.get("id"), outsider.key(), Map.of("body", "x")))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
	}

	@Test
	void mentionCallsWithDiscordIdOrNameAndCanBeTurnedOff() {
		TeamInfo.Created team = team("멘션팀", "mention");
		Member yejun = member(team, "김예준");
		Member seo = member(team, "박서연");
		Member kim = member(team, "김");
		put("/api/me/discord", seo.key(), Map.of("discordUserId", SEO_DISCORD));
		Map<?, ?> card = card(team, "결제 화면", yejun);
		String cardId = (String) card.get("id");
		String longTail = "가".repeat(150);

		Map<?, ?> c = post("/api/cards/" + cardId + "/comments", yejun.key(),
				Map.of("body", "@박서연 이거 봐 주세요 @김예준 " + longTail));
		assertThat(String.valueOf(c.get("mentions"))).contains("박서연", "김예준").doesNotContain("김,");
		String body = await("mention", 1).getFirst().body();
		assertThat(body).contains("<@" + SEO_DISCORD + "> 박서연", "김예준이 #" + card.get("number") + " 결제 화면",
				"http://web.test/?tab=board&card=" + card.get("number"), "\"users\":[\"" + SEO_DISCORD + "\"]");
		assertThat(body).doesNotContain(longTail);
		pause();
		assertThat(hitsFor("mention")).hasSize(1);

		post("/api/cards/" + cardId + "/comments", seo.key(), Map.of("body", "@김 확인"));
		String noId = await("mention", 2).get(1).body();
		assertThat(noId).contains("💬 김 박서연이").doesNotContain("<@");

		patch("/api/teams/" + team.id() + "/alerts", team.teamKey(), Map.of("mention", false));
		assertThat(get("/api/teams/" + team.id() + "/alerts", team.teamKey())).contains("\"mention\":false");
		post("/api/cards/" + cardId + "/comments", yejun.key(), Map.of("body", "@박서연 꺼짐"));
		pause();
		assertThat(hitsFor("mention")).hasSize(2);
		assertThat(kim.id()).isNotNull();
	}

	@Test
	void threadQueryCountStaysConstant() {
		TeamInfo.Created team = team("쿼리팀", "query");
		Member yejun = member(team, "김예준");
		String cardId = (String) card(team, "쿼리 카드", yejun).get("id");
		addRecords(yejun, cardId, 1);
		long small = countSql(() -> items(team.teamKey(), cardId));
		addRecords(yejun, cardId, 4);
		long large = countSql(() -> items(team.teamKey(), cardId));
		assertThat(large).isEqualTo(small);
	}

	@Test
	void cardForMemberCarriesCommentsSinceTheirLastSession() {
		TeamInfo.Created team = team("문맥팀", "ctx");
		Member yejun = member(team, "김예준");
		Member seo = member(team, "박서연");
		String cardId = (String) card(team, "문맥 카드", yejun).get("id");

		assertThat(get("/api/cards/" + cardId, yejun.key())).contains("\"recentComments\":[]");
		post("/api/cards/" + cardId + "/comments", seo.key(), Map.of("body", "세션 전 댓글"));
		assertThat(get("/api/cards/" + cardId, yejun.key())).contains("세션 전 댓글");

		String s = "c-" + UUID.randomUUID();
		event(yejun, Map.of("event", "SessionStart", "sessionId", s, "cardId", cardId));
		event(yejun, Map.of("event", "SessionEnd", "sessionId", s));
		pause();
		post("/api/cards/" + cardId + "/comments", seo.key(), Map.of("body", "세션 뒤 요청"));
		String forYejun = get("/api/cards/" + cardId, yejun.key());
		assertThat(forYejun).contains("세션 뒤 요청").doesNotContain("세션 전 댓글");
		// 박서연은 이 카드 세션이 없으니 최근 댓글을 모두 받는다. 팀 키에는 붙지 않는다.
		assertThat(get("/api/cards/" + cardId, seo.key())).contains("세션 전 댓글", "세션 뒤 요청");
		assertThat(get("/api/cards/" + cardId, team.teamKey())).contains("\"recentComments\":null");
	}

	// ---- 도움 ----

	private void addRecords(Member m, String cardId, int n) {
		for (int i = 0; i < n; i++) {
			String s = "q-" + UUID.randomUUID();
			event(m, Map.of("event", "SessionStart", "sessionId", s, "cardId", cardId));
			event(m, Map.of("event", "Stop", "sessionId", s, "changedFiles", List.of("m" + i + "/A.java")));
			post("/api/cards/" + cardId + "/comments", m.key(), Map.of("body", "댓글 " + i));
		}
	}

	private long countSql(Runnable action) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.clear();
		action.run();
		return statistics.getPrepareStatementCount();
	}

	@SuppressWarnings("unchecked")
	private List<Map<?, ?>> items(String key, String cardId) {
		Map<?, ?> thread = http.get().uri("/api/cards/" + cardId + "/thread")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key).retrieve().body(Map.class);
		return (List<Map<?, ?>>) thread.get("items");
	}

	private void pause() {
		try {
			Thread.sleep(700);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private List<Hit> await(String name, int count) {
		long until = System.currentTimeMillis() + 8_000;
		while (hitsFor(name).size() < count && System.currentTimeMillis() < until) {
			try {
				Thread.sleep(50);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		assertThat(hitsFor(name)).hasSizeGreaterThanOrEqualTo(count);
		return hitsFor(name);
	}

	private List<Hit> hitsFor(String name) {
		return hits.stream().filter(h -> h.path().contains("/" + name + "/")).toList();
	}

	private Map<?, ?> event(Member m, Map<String, Object> fields) {
		Map<String, Object> body = new HashMap<>(fields);
		body.put("eventId", "e-" + UUID.randomUUID());
		body.putIfAbsent("agent", "claude-code");
		body.put("occurredAt", Instant.now().toString());
		return post("/v1/events", m.key(), body);
	}

	private Map<?, ?> card(TeamInfo.Created team, String title, Member assignee) {
		Map<?, ?> card = post("/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", title, "assigneeId", assignee.id(), "fileScope", List.of()));
		patch("/api/cards/" + card.get("id") + "/status", team.teamKey(), Map.of("status", "IN_PROGRESS"));
		return card;
	}

	private TeamInfo.Created team(String name, String hook) {
		TeamInfo.Created t = http.post()
			.uri("/api/teams")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", name + "-" + UUID.randomUUID().toString().substring(0, 8)))
			.retrieve()
			.body(TeamInfo.Created.class);
		patch("/api/teams/" + t.id() + "/digest", t.teamKey(), Map.of("webhookUrl",
				"http://127.0.0.1:" + fake.getAddress().getPort() + "/api/webhooks/" + hook + "/token", "enabled", false));
		return t;
	}

	private Member member(TeamInfo.Created team, String name) {
		MemberInfo m = http.post()
			.uri("/api/teams/" + team.id() + "/members")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", name, "agent", "claude-code"))
			.retrieve()
			.body(MemberInfo.class);
		String key = http.post()
			.uri("/api/teams/" + team.id() + "/members/" + m.id() + "/keys")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.retrieve()
			.body(TeamInfo.IssuedKey.class)
			.key();
		return new Member(m.id(), key);
	}

	private String get(String path, String key) {
		return http.get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + key).retrieve().body(String.class);
	}

	private void delete(String path, String key) {
		http.delete().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + key).retrieve().toBodilessEntity();
	}

	private Map<?, ?> post(String path, String key, Object body) {
		return http.post().uri(path).contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key).body(body).retrieve().body(Map.class);
	}

	private Map<?, ?> put(String path, String key, Object body) {
		return http.put().uri(path).contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key).body(body).retrieve().body(Map.class);
	}

	private Map<?, ?> patch(String path, String key, Object body) {
		return http.patch().uri(path).contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key).body(body).retrieve().body(Map.class);
	}

}
