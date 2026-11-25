package dev.teamai;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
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

import dev.teamai.digest.DigestService;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 매일 진행 요약: 설정(팀 키 전용, 웹훅 가림), 지금 보내 보기, 스케줄(고정 시각)과 하루 한 번. 디스코드 대신 가짜 HTTP 서버. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "teamai.digest.scheduler.enabled=false", "teamai.digest.webhook-prefixes=http://127.0.0.1:" })
class DigestIntegrationTest {

	record Hit(String path, String body) {
	}

	@LocalServerPort
	int port;

	@Autowired
	DigestService digests;

	RestClient http;

	HttpServer fake;

	final List<Hit> hits = new CopyOnWriteArrayList<>();

	@BeforeEach
	void setUp() throws Exception {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
		fake = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		fake.createContext("/", ex -> {
			String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			hits.add(new Hit(ex.getRequestURI().getPath(), body));
			int code = ex.getRequestURI().getPath().contains("broken") ? 500 : 204;
			ex.sendResponseHeaders(code, -1);
			ex.close();
		});
		fake.start();
	}

	@AfterEach
	void tearDown() {
		fake.stop(0);
	}

	String hook(String name) {
		return "http://127.0.0.1:" + fake.getAddress().getPort() + "/api/webhooks/" + name + "/secret-token-wxyz";
	}

	List<Hit> hitsFor(String name) {
		return hits.stream().filter(h -> h.path().contains("/" + name + "/")).toList();
	}

	@Test
	void settingIsTeamKeyOnlyAndHidesWebhook() {
		TeamInfo.Created team = team("설정팀");
		String memberKey = memberKey(team, "지민");
		Map<?, ?> saved = patch("/api/teams/" + team.id() + "/digest", team.teamKey(),
				Map.of("webhookUrl", hook("set"), "sendHour", 8, "enabled", true));
		assertThat(saved.get("webhookHint")).isEqualTo("…wxyz");
		assertThat(saved.get("sendHour")).isEqualTo(8);
		String read = get("/api/teams/" + team.id() + "/digest", team.teamKey());
		assertThat(read).doesNotContain("secret-token").contains("…wxyz", "Asia/Seoul");

		Map<?, ?> off = patch("/api/teams/" + team.id() + "/digest", team.teamKey(),
				Map.of("sendHour", 9, "enabled", false));
		assertThat(off.get("enabled")).isEqualTo(false);
		assertThat(off.get("webhookHint")).isEqualTo("…wxyz");

		assertThatThrownBy(() -> get("/api/teams/" + team.id() + "/digest", memberKey))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> patch("/api/teams/" + team.id() + "/digest", memberKey, Map.of("enabled", true)))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> patch("/api/teams/" + team.id() + "/digest", team.teamKey(),
				Map.of("webhookUrl", "http://evil.example/x")))
			.isInstanceOf(HttpClientErrorException.BadRequest.class);
		TeamInfo.Created other = team("남의팀");
		assertThatThrownBy(() -> get("/api/teams/" + team.id() + "/digest", other.teamKey()))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
	}

	@Test
	void sendNowPostsDigestWithoutPromptsOrOtherTeams() {
		TeamInfo.Created team = team("시험팀");
		String key = memberKey(team, "지민");
		Instant t = Instant.now().minusSeconds(60);
		String s = session(key, t, "비밀 프롬프트 원문");
		post("/v1/sessions/" + s + "/summary", key, Map.of("structured", Map.of("headline", "401 응답 추가", "status",
				"in_progress", "headsUp", List.of("응답 모양 바뀜"), "remaining", List.of("재발급 경로"))));
		Map<?, ?> card = post("/api/teams/" + team.id() + "/cards", team.teamKey(), Map.of("title", "로그인 고치기"));
		patch("/api/cards/" + card.get("id") + "/status", team.teamKey(), Map.of("status", "IN_REVIEW"));

		TeamInfo.Created other = team("남의팀");
		String otherKey = memberKey(other, "남");
		String os = session(otherKey, t, null);
		post("/v1/sessions/" + os + "/summary", otherKey, Map.of("summary", "남의 팀 작업"));

		patch("/api/teams/" + team.id() + "/digest", team.teamKey(), Map.of("webhookUrl", hook("now")));
		Map<?, ?> result = post("/api/teams/" + team.id() + "/digest/test", team.teamKey(), null);
		assertThat(result.get("messages")).isEqualTo(1);
		List<Hit> got = hitsFor("now");
		assertThat(got).hasSize(1);
		assertThat(got.getFirst().body()).contains("401 응답 추가 · 진행 중", "재발급 경로", "응답 모양 바뀜",
				"로그인 고치기: 할 일 → 리뷰 중");
		assertThat(got.getFirst().body()).doesNotContain("비밀 프롬프트 원문", "남의 팀 작업");

		assertThatThrownBy(() -> post("/api/teams/" + team.id() + "/digest/test", key, null))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
	}

	@Test
	void schedulerSendsOncePerDayAtSendHourAndSkipsEmptyDays() {
		TeamInfo.Created team = team("스케줄팀");
		String key = memberKey(team, "지민");
		String s = session(key, kst("2026-01-09T20:00"), null);
		post("/v1/sessions/" + s + "/summary", key, Map.of("summary", "어제 한 일\n자세히"));
		patch("/api/teams/" + team.id() + "/digest", team.teamKey(),
				Map.of("webhookUrl", hook("sched"), "sendHour", 9, "enabled", true));
		TeamInfo.Created broken = team("고장팀");
		String bkey = memberKey(broken, "민수");
		session(bkey, kst("2026-01-09T21:00"), null);
		patch("/api/teams/" + broken.id() + "/digest", broken.teamKey(), Map.of("webhookUrl", hook("broken")));

		digests.runDue(kst("2026-01-10T08:59"));
		assertThat(hitsFor("sched")).isEmpty();

		digests.runDue(kst("2026-01-10T09:00"));
		assertThat(hitsFor("sched")).hasSize(1);
		assertThat(hitsFor("sched").getFirst().body()).contains("__지민__", "어제 한 일").doesNotContain("자세히");
		assertThat(hitsFor("broken")).hasSize(1);

		digests.runDue(kst("2026-01-10T09:01"));
		digests.runDue(kst("2026-01-10T15:00"));
		assertThat(hitsFor("sched")).hasSize(1);
		assertThat(hitsFor("broken")).hasSize(1);

		digests.runDue(kst("2026-01-11T09:00"));
		assertThat(hitsFor("sched")).hasSize(1);
	}

	static Instant kst(String local) {
		return LocalDateTime.parse(local).atZone(DigestService.ZONE).toInstant();
	}

	private String session(String key, Instant t, String prompt) {
		String s = "dg-" + UUID.randomUUID();
		post("/v1/events", key, new IncomingEvent("a-" + s, "SessionStart", "claude-code", s, t, null, null, null, null,
				"startup", null, null, null, null));
		if (prompt != null) {
			post("/v1/events", key, new IncomingEvent("b-" + s, "UserPromptSubmit", "claude-code", s, t.plusSeconds(1),
					null, null, null, null, null, null, prompt, null));
		}
		return s;
	}

	private TeamInfo.Created team(String name) {
		return http.post()
			.uri("/api/teams")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", name + "-" + UUID.randomUUID().toString().substring(0, 8)))
			.retrieve()
			.body(TeamInfo.Created.class);
	}

	private String memberKey(TeamInfo.Created team, String name) {
		MemberInfo m = http.post()
			.uri("/api/teams/" + team.id() + "/members")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", name, "agent", "claude-code"))
			.retrieve()
			.body(MemberInfo.class);
		return http.post()
			.uri("/api/teams/" + team.id() + "/members/" + m.id() + "/keys")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.retrieve()
			.body(TeamInfo.IssuedKey.class)
			.key();
	}

	private String get(String path, String key) {
		return http.get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + key).retrieve().body(String.class);
	}

	private Map<?, ?> post(String path, String key, Object body) {
		var spec = http.post().uri(path).contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		if (body != null) {
			spec = spec.body(body);
		}
		return spec.retrieve().body(Map.class);
	}

	private Map<?, ?> patch(String path, String key, Object body) {
		return http.patch()
			.uri(path)
			.contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.body(body)
			.retrieve()
			.body(Map.class);
	}

}
