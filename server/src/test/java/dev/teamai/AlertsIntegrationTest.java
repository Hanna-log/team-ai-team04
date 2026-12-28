package dev.teamai;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 실시간 디스코드 알림: 겹침 세 출처(AI 세션·IntelliJ 편집 중·직접 커밋), @부르기, 2시간 안 중복 막기, 묶음, 종류별 끄기, 규칙 승인 요청,
 * 검사 실패, 원문 제외, 다른 팀 제외, 웹훅 실패에도 수집 정상. 디스코드 대신 테스트 안의 가짜 HTTP 서버로 받는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "teamai.digest.scheduler.enabled=false", "teamai.digest.webhook-prefixes=http://127.0.0.1:",
				"teamai.web-url=http://web.test/", "teamai.alerts.retry-delays-ms=10,10" })
class AlertsIntegrationTest {

	static final String YEJUN_DISCORD = "123456789012345678";

	static final String SEO_DISCORD = "876543210987654321";

	record Hit(String path, String body) {
	}

	record Member(UUID id, String key) {
	}

	@LocalServerPort
	int port;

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
			ex.sendResponseHeaders(ex.getRequestURI().getPath().contains("broken") ? 500 : 204, -1);
			ex.close();
		});
		fake.start();
	}

	@AfterEach
	void tearDown() {
		fake.stop(0);
	}

	@Test
	void aiSessionOverlapCallsCardOwnerOnceAndBundlesFiles() {
		TeamInfo.Created team = team("AI겹침팀", "ai");
		Member yejun = member(team, "김예준");
		Member seo = member(team, "박서연");
		discord(yejun, YEJUN_DISCORD);
		Map<?, ?> card = card(team, "로그인 API 만들기", yejun, List.of("src/auth/**"));

		String s = "ai-" + UUID.randomUUID();
		event(seo, Map.of("event", "SessionStart", "sessionId", s));
		event(seo, Map.of("event", "UserPromptSubmit", "sessionId", s, "prompt", "비밀 프롬프트 원문"));
		event(seo, Map.of("event", "Stop", "sessionId", s, "changedFiles",
				List.of("src/auth/LoginService.java", "src/auth/Token.java", "README.md")));

		List<Hit> got = await("ai", 1);
		String body = got.getFirst().body();
		assertThat(body).contains("<@" + YEJUN_DISCORD + "> 김예준", "박서연이", "`src/auth/LoginService.java`",
				"`src/auth/Token.java`", "(AI 세션)", "#" + card.get("number") + " 로그인 API 만들기",
				"건드릴 파일 범위와 겹쳐요", "http://web.test/?tab=board&card=" + card.get("number"),
				"\"users\":[\"" + YEJUN_DISCORD + "\"]");
		assertThat(body).doesNotContain("비밀 프롬프트 원문", "README.md");

		// 같은 두 사람·같은 카드 범위: 2시간 안에는 다시 안 간다.
		event(seo, Map.of("event", "Stop", "sessionId", s, "changedFiles", List.of("src/auth/LoginService.java")));
		quiet();
		assertThat(hitsFor("ai")).hasSize(1);
	}

	@Test
	void intellijEditingOverlapWithAiSessionHasNoMentionWithoutId() {
		TeamInfo.Created team = team("IDE겹침팀", "ide");
		Member yejun = member(team, "김예준");
		Member seo = member(team, "박서연");
		String s = "ai-" + UUID.randomUUID();
		event(yejun, Map.of("event", "SessionStart", "sessionId", s));
		event(yejun, Map.of("event", "PostToolUse", "sessionId", s, "toolName", "Edit", "filePath", "src/a/A.java"));

		event(seo, Map.of("event", "HumanWork", "agent", "intellij", "sessionId", "ide-editing", "changedFiles",
				List.of("src/a/A.java")));
		String body = await("ide", 1).getFirst().body();
		assertThat(body).contains("김예준", "박서연이 `src/a/A.java`를 고치기 시작했어요 (직접 작업 · IntelliJ)",
				"김예준의 AI 세션이 고치고 있는 파일이에요", "http://web.test/?tab=now");
		assertThat(body).doesNotContain("<@");

		// 1분마다 오는 편집 중 보고는 반복해서 알리지 않는다.
		event(seo, Map.of("event", "HumanWork", "agent", "intellij", "sessionId", "ide-editing", "changedFiles",
				List.of("src/a/A.java")));
		quiet();
		assertThat(hitsFor("ide")).hasSize(1);
	}

	@Test
	void directCommitAndAiOnHumanWork() {
		TeamInfo.Created team = team("커밋겹침팀", "commit");
		Member yejun = member(team, "김예준");
		Member seo = member(team, "박서연");
		discord(seo, SEO_DISCORD);
		Map<?, ?> card = card(team, "결제 고치기", yejun, List.of());
		String s = "ai-" + UUID.randomUUID();
		event(yejun, Map.of("event", "SessionStart", "sessionId", s, "cardId", card.get("id")));
		event(yejun, Map.of("event", "Stop", "sessionId", s, "changedFiles", List.of("src/pay/Pay.java")));

		event(seo, Map.of("event", "HumanWork", "agent", "git", "sessionId", "git-human", "changedFiles", List.of(),
				"commit", Map.of("hash", "abcdef12", "message", "결제 수정", "branch", "main", "files",
						List.of("src/pay/Pay.java"))));
		String commit = await("commit", 1).getFirst().body();
		assertThat(commit).contains("박서연이 `src/pay/Pay.java`를 고치기 시작했어요 (직접 작업 · 커밋)",
				"김예준의 #" + card.get("number") + " 결제 고치기 카드와 겹쳐요.")
			.doesNotContain("범위", "결제 수정");

		// AI가 사람 팀원이 직접 작업 중인 파일을 고치면 그 사람을 부른다.
		event(seo, Map.of("event", "HumanWork", "agent", "git", "sessionId", "git-human", "changedFiles",
				List.of("docs/plan.md")));
		quiet();
		event(yejun, Map.of("event", "Stop", "sessionId", s, "changedFiles",
				List.of("src/pay/Pay.java", "docs/plan.md")));
		List<Hit> got = await("commit", 2);
		assertThat(got.get(1).body()).contains("<@" + SEO_DISCORD + "> 박서연", "김예준이 `docs/plan.md`",
				"박서연이 직접 작업 중인 파일이에요");
	}

	@Test
	void gitMergeAndCheckoutHooksDoNotSendFalseOverlapAlerts() {
		TeamInfo.Created team = team("머지제외팀", "mergeskip");
		Member yejun = member(team, "김예준");
		Member seo = member(team, "박서연");
		card(team, "콘텐츠 구현", yejun, List.of("src/content/**"));

		// post-merge / post-checkout (git-human-work, commit 없음)
		event(seo, Map.of("event", "HumanWork", "agent", "git", "source", "git-hook", "sessionId", "git-human-work",
				"changedFiles", List.of("src/content/ContentService.java")));
		// merge 커밋 (post-commit)
		event(seo, Map.of("event", "HumanWork", "agent", "git", "source", "git-hook", "sessionId", "git-human-work",
				"changedFiles", List.of("src/content/ContentService.java"), "commit",
				Map.of("hash", "deadbeef", "message", "merge : develop 최신 내용 반영 [#101]", "branch", "feat/dm-101",
						"files", List.of("src/content/ContentService.java"))));
		quiet();
		assertThat(hitsFor("mergeskip")).isEmpty();

		// 일반 기능 커밋은 여전히 겹침 알림을 보낸다.
		event(seo, Map.of("event", "HumanWork", "agent", "git", "source", "git-hook", "sessionId", "git-human-work",
				"changedFiles", List.of("src/content/ContentService.java"), "commit",
				Map.of("hash", "cafe1234", "message", "feat(content) : 수정 [#101]", "branch", "feat/dm-101",
						"files", List.of("src/content/ContentService.java"))));
		assertThat(await("mergeskip", 1).getFirst().body()).contains("ContentService.java", "(직접 작업 · 커밋)");
	}

	@Test
	void overlapOffAndOtherTeamsAreSeparate() {
		TeamInfo.Created team = team("끈팀", "off");
		Member yejun = member(team, "김예준");
		Member seo = member(team, "박서연");
		card(team, "끈 카드", yejun, List.of("src/**"));
		patch("/api/teams/" + team.id() + "/alerts", team.teamKey(), Map.of("overlap", false));

		TeamInfo.Created other = team("남의팀", "other");
		Member outsider = member(other, "남");
		event(outsider, Map.of("event", "HumanWork", "agent", "git", "sessionId", "git-human", "changedFiles",
				List.of("src/x.java")));

		event(seo, Map.of("event", "HumanWork", "agent", "git", "sessionId", "git-human", "changedFiles",
				List.of("src/x.java")));
		quiet();
		assertThat(hitsFor("off")).isEmpty();
		assertThat(hitsFor("other")).isEmpty();

		patch("/api/teams/" + team.id() + "/alerts", team.teamKey(), Map.of("overlap", true));
		event(seo, Map.of("event", "HumanWork", "agent", "git", "sessionId", "git-human", "changedFiles",
				List.of("src/y.java")));
		assertThat(await("off", 1).getFirst().body()).contains("끈 카드").doesNotContain("남");
		assertThat(hitsFor("other")).isEmpty();
	}

	@Test
	void rulePendingCallsEveryoneButTheChanger() {
		TeamInfo.Created team = team("규칙팀", "rules");
		Member yejun = member(team, "김예준");
		Member seo = member(team, "박서연");
		discord(yejun, YEJUN_DISCORD);
		discord(seo, SEO_DISCORD);
		event(yejun, Map.of("event", "Stop", "sessionId", "r1", "ruleFiles", List.of(rule("# 규칙\n처음"))));
		quiet();
		assertThat(hitsFor("rules")).isEmpty();
		event(yejun, Map.of("event", "Stop", "sessionId", "r1", "ruleFiles", List.of(rule("# 규칙\n비밀 규칙 내용"))));
		String body = await("rules", 1).getFirst().body();
		assertThat(body).contains("공용 규칙 `CLAUDE.md` 내용이 바뀌었어요", "v2", "<@" + SEO_DISCORD + "> 박서연",
				"http://web.test/?tab=rules")
			.doesNotContain("<@" + YEJUN_DISCORD + ">", "김예준", "비밀 규칙 내용");

		patch("/api/teams/" + team.id() + "/alerts", team.teamKey(), Map.of("rules", false));
		event(yejun, Map.of("event", "Stop", "sessionId", "r1", "ruleFiles", List.of(rule("# 규칙\n세 번째"))));
		quiet();
		assertThat(hitsFor("rules")).hasSize(1);
	}

	@Test
	void digestListsPendingRulesButNotAcceptedOnesWithOldFindings() {
		TeamInfo.Created team = team("요약규칙팀", "digestrules");
		Member yejun = member(team, "김예준");
		patch("/api/teams/" + team.id() + "/alerts", team.teamKey(), Map.of("rules", false));
		event(yejun, Map.of("event", "Stop", "sessionId", "d1", "ruleFiles",
				List.of(rule("# 규칙\n토큰은 Redis, 파일 업로드는 S3"))));
		assertThat(get("/api/teams/" + team.id() + "/rules", team.teamKey())).contains("\"suspicious\":true");
		post("/api/teams/" + team.id() + "/digest/test", team.teamKey(), Map.of());
		assertThat(await("digestrules", 1).getFirst().body()).contains("매일 진행 요약").doesNotContain("CLAUDE.md");

		event(yejun, Map.of("event", "Stop", "sessionId", "d1", "ruleFiles", List.of(rule("# 규칙\n두 번째"))));
		post("/api/teams/" + team.id() + "/digest/test", team.teamKey(), Map.of());
		assertThat(await("digestrules", 2).get(1).body()).contains("규칙 변경 승인 대기: CLAUDE.md v2");
	}

	@Test
	void failedCheckAtSessionEndAlertsTheMemberWithCard() {
		TeamInfo.Created team = team("검사팀", "check");
		Member yejun = member(team, "김예준");
		discord(yejun, YEJUN_DISCORD);
		Map<?, ?> card = card(team, "목록 API", yejun, List.of());
		String s = "ck-" + UUID.randomUUID();
		event(yejun, Map.of("event", "SessionStart", "sessionId", s, "cardId", card.get("id")));
		event(yejun, Map.of("event", "ArchCheck", "sessionId", s, "archCheck",
				Map.of("result", "failed", "summary", "OrderRepository 비밀 요약", "durationMs", 10, "kind",
						"n-plus-one")));
		quiet();
		assertThat(hitsFor("check")).isEmpty();
		event(yejun, Map.of("event", "SessionEnd", "sessionId", s));
		String body = await("check", 1).getFirst().body();
		assertThat(body).contains("<@" + YEJUN_DISCORD + "> 김예준의 세션이 N+1 검사 실패인 채로 끝났어요",
				"#" + card.get("number") + " 목록 API").doesNotContain("비밀 요약");

		String passed = "ck-" + UUID.randomUUID();
		event(yejun, Map.of("event", "ArchCheck", "sessionId", passed, "archCheck",
				Map.of("result", "passed", "durationMs", 10)));
		event(yejun, Map.of("event", "SessionEnd", "sessionId", passed));
		patch("/api/teams/" + team.id() + "/alerts", team.teamKey(), Map.of("check", false));
		String off = "ck-" + UUID.randomUUID();
		event(yejun, Map.of("event", "ArchCheck", "sessionId", off, "archCheck",
				Map.of("result", "failed", "durationMs", 10)));
		event(yejun, Map.of("event", "SessionEnd", "sessionId", off));
		quiet();
		assertThat(hitsFor("check")).hasSize(1);
	}

	@Test
	void brokenWebhookRetriesAndIngestStillAccepts() {
		TeamInfo.Created team = team("고장팀", "broken");
		Member yejun = member(team, "김예준");
		Member seo = member(team, "박서연");
		card(team, "고장 카드", yejun, List.of("src/**"));
		long start = System.nanoTime();
		Map<?, ?> r = event(seo, Map.of("event", "HumanWork", "agent", "git", "sessionId", "git-human",
				"changedFiles", List.of("src/z.java")));
		assertThat(r.get("accepted")).isEqualTo(1);
		assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2_000);
		assertThat(await("broken", 3)).hasSize(3);
		quiet();
		assertThat(hitsFor("broken")).hasSize(3);
		assertThatThrownBy(() -> post("/api/teams/" + team.id() + "/alerts/test", team.teamKey(), Map.of()))
			.isInstanceOf(HttpServerErrorException.class);
	}

	@Test
	void discordIdIsSelfServiceAndSettingsAreTeamKeyOnly() {
		TeamInfo.Created team = team("아이디팀", "id");
		Member yejun = member(team, "김예준");
		Member seo = member(team, "박서연");
		Map<?, ?> me = put("/api/me/discord", yejun.key(), Map.of("discordUserId", " " + YEJUN_DISCORD + " "));
		assertThat(me.get("discordUserId")).isEqualTo(YEJUN_DISCORD);
		assertThatThrownBy(() -> put("/api/me/discord", yejun.key(), Map.of("discordUserId", "@yejun")))
			.isInstanceOf(HttpClientErrorException.BadRequest.class);
		assertThatThrownBy(() -> put("/api/me/discord", team.teamKey(), Map.of("discordUserId", YEJUN_DISCORD)))
			.isInstanceOf(HttpClientErrorException.class);
		assertThat(get("/api/teams/" + team.id() + "/members", team.teamKey())).contains(YEJUN_DISCORD);
		assertThat(get("/api/teams/" + team.id() + "/members", yejun.key())).contains(YEJUN_DISCORD);
		assertThat(get("/api/teams/" + team.id() + "/members", seo.key())).doesNotContain(YEJUN_DISCORD);
		Map<String, Object> clear = new HashMap<>();
		clear.put("discordUserId", null);
		assertThat(put("/api/me/discord", yejun.key(), clear).get("discordUserId")).isNull();

		assertThat(get("/api/teams/" + team.id() + "/alerts", team.teamKey())).contains("\"overlap\":true",
				"\"rules\":true", "\"check\":true", "\"webhookConfigured\":true");
		assertThatThrownBy(() -> get("/api/teams/" + team.id() + "/alerts", seo.key()))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> patch("/api/teams/" + team.id() + "/alerts", seo.key(), Map.of("overlap", false)))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		post("/api/teams/" + team.id() + "/alerts/test", team.teamKey(), Map.of());
		assertThat(await("id", 1).getFirst().body()).contains("실시간 알림 시험", "http://web.test/?tab=now");
	}

	// ---- 도움 ----

	private void quiet() {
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

	private Map<String, Object> rule(String content) {
		return Map.of("path", "CLAUDE.md", "hash", "h", "content", content, "truncated", false);
	}

	private Map<?, ?> event(Member m, Map<String, Object> fields) {
		Map<String, Object> body = new HashMap<>(fields);
		body.put("eventId", "e-" + UUID.randomUUID());
		body.putIfAbsent("agent", "claude-code");
		body.put("occurredAt", Instant.now().toString());
		return post("/v1/events", m.key(), body);
	}

	private void discord(Member m, String id) {
		put("/api/me/discord", m.key(), Map.of("discordUserId", id));
	}

	private Map<?, ?> card(TeamInfo.Created team, String title, Member assignee, List<String> scope) {
		Map<?, ?> card = post("/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", title, "assigneeId", assignee.id(), "fileScope", scope));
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
