package dev.teamai;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import dev.teamai.digest.DigestComposer;
import dev.teamai.rules.RuleViews;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 공용 규칙 변경 이력: 첫 버전은 기준, 그 뒤는 승인 대기, 같은 내용은 한 번, 다른 팀 제외, 차이 계산, 옛 훅 이벤트 호환. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "teamai.digest.scheduler.enabled=false")
class RulesIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void firstVersionIsBaselineAndLaterChangesArePendingOnceWithDiff() {
		TeamInfo.Created team = team("규칙팀");
		String jimin = memberKey(team, "지민");
		String minsu = memberKey(team, "민수");

		send(jimin, "SessionStart", rule("AGENTS.md", "# 규칙\n테스트 먼저\n"));
		Map<?, ?> first = get("/api/teams/" + team.id() + "/rules", team.teamKey(), Map.class);
		assertThat((List<?>) first.get("pending")).isEmpty();
		assertThat((List<?>) first.get("files")).hasSize(1);

		send(minsu, "Stop", rule("AGENTS.md", "# 규칙\n테스트 먼저\npush 금지 token=abcdefgh123\n"));
		// 같은 내용이 다른 팀원에게서 와도 한 번만
		send(jimin, "HumanWork", rule("AGENTS.md", "# 규칙\n테스트 먼저\npush 금지 token=abcdefgh123\n"));
		send(jimin, "SessionStart", rule("AGENTS.md", "# 규칙\n테스트 먼저\n"));

		Map<?, ?> overview = get("/api/teams/" + team.id() + "/rules", jimin, Map.class);
		List<?> pending = (List<?>) overview.get("pending");
		assertThat(pending).hasSize(1);
		Map<?, ?> p = (Map<?, ?>) pending.getFirst();
		assertThat(p.get("path")).isEqualTo("AGENTS.md");
		assertThat(p.get("memberName")).isEqualTo("민수");
		assertThat(p.get("versionNo")).isEqualTo(2);

		List<?> history = get("/api/teams/" + team.id() + "/rules/history?path=AGENTS.md", team.teamKey(),
				List.class);
		assertThat(history).hasSize(2);
		Map<?, ?> latest = (Map<?, ?>) history.getFirst();
		assertThat(latest.get("status")).isEqualTo("PENDING");
		assertThat((String) latest.get("content")).contains("[REDACTED]").doesNotContain("abcdefgh123");
		assertThat((List<?>) latest.get("diff")).anySatisfy(d -> {
			Map<?, ?> line = (Map<?, ?>) d;
			assertThat(line.get("kind")).isEqualTo("add");
			assertThat((String) line.get("text")).startsWith("push 금지");
		});
		Map<?, ?> base = (Map<?, ?>) history.getLast();
		assertThat(base.get("status")).isEqualTo("BASELINE");
		assertThat((List<?>) base.get("diff")).isEmpty();
	}

	@Test
	void otherTeamCannotSeeAndHasOwnBaseline() {
		TeamInfo.Created team = team("우리팀");
		TeamInfo.Created other = team("남의팀");
		String key = memberKey(team, "지민");
		String otherKey = memberKey(other, "남");
		send(key, "SessionStart", rule("CLAUDE.md", "a\n"));
		send(key, "Stop", rule("CLAUDE.md", "b\n"));
		send(otherKey, "SessionStart", rule("CLAUDE.md", "b\n"));

		Map<?, ?> theirs = get("/api/teams/" + other.id() + "/rules", other.teamKey(), Map.class);
		assertThat((List<?>) theirs.get("pending")).isEmpty();
		assertThatThrownBy(() -> get("/api/teams/" + team.id() + "/rules", otherKey, Map.class))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> get("/api/teams/" + team.id() + "/rules/history?path=CLAUDE.md", other.teamKey(),
				List.class))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
	}

	@Test
	void oldHookEventsWithoutRuleFilesStillAccepted() {
		TeamInfo.Created team = team("옛훅팀");
		String key = memberKey(team, "지민");
		Map<?, ?> result = post("/v1/events", key, Map.of("eventId", UUID.randomUUID().toString(), "event", "Stop",
				"sessionId", "s-old", "changedFiles", List.of("a.txt")));
		assertThat(result.get("accepted")).isEqualTo(1);
	}

	@Test
	void digestHeadsUpListsPendingRuleChanges() {
		List<String> parts = DigestComposer.compose("팀", LocalDate.of(2026, 11, 25), List.of(), List.of(), List.of(),
				List.of(new RuleViews.PendingChange(UUID.randomUUID(), "AGENTS.md", 2, "민수", Instant.now())));
		assertThat(parts).hasSize(1);
		assertThat(parts.getFirst()).contains("**주의**", "규칙 변경 승인 대기: AGENTS.md v2 (민수)");
	}

	@Test
	void otherMemberApprovesAndOlderPendingAreSuperseded() {
		TeamInfo.Created team = team("승인팀");
		String jimin = memberKey(team, "지민");
		String minsu = memberKey(team, "민수");
		String base = "/api/teams/" + team.id() + "/rules";
		send(jimin, "SessionStart", rule("AGENTS.md", "a\n"));
		send(minsu, "Stop", rule("AGENTS.md", "b\n"));
		send(minsu, "Stop", rule("AGENTS.md", "c\n"));
		send(minsu, "Stop", rule("AGENTS.md", "d\n"));
		List<?> history = get(base + "/history?path=AGENTS.md", jimin, List.class);
		String v3 = (String) ((Map<?, ?>) history.get(1)).get("id");

		// 변경한 본인, 팀 키는 거부
		assertThatThrownBy(() -> post(base + "/versions/" + v3 + "/approve", minsu, Map.of()))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> post(base + "/versions/" + v3 + "/approve", team.teamKey(), Map.of()))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);

		Map<?, ?> approval = post(base + "/versions/" + v3 + "/approve", jimin, Map.of());
		assertThat(approval.get("status")).isEqualTo("APPROVED");
		assertThat(approval.get("approvedByName")).isEqualTo("지민");
		assertThat(approval.get("supersededCount")).isEqualTo(1);

		List<?> after = get(base + "/history?path=AGENTS.md", team.teamKey(), List.class);
		assertThat(after.stream().map(x -> (Object) ((Map<?, ?>) x).get("status")).toList()).containsExactly("PENDING", "APPROVED", "SUPERSEDED", "BASELINE");
		assertThat(((Map<?, ?>) after.get(1)).get("approvedAt")).isNotNull();
		// v4는 아직 승인 대기라 경고 띠·매일 요약에 남는다
		List<?> pending = (List<?>) get(base, jimin, Map.class).get("pending");
		assertThat(pending.stream().map(x -> (Object) ((Map<?, ?>) x).get("versionNo")).toList()).containsExactly(4);

		String v4 = (String) ((Map<?, ?>) after.getFirst()).get("id");
		post(base + "/versions/" + v4 + "/approve", jimin, Map.of());
		assertThat((List<?>) get(base, jimin, Map.class).get("pending")).isEmpty();
		// 이미 승인된 버전은 다시 승인할 수 없다
		assertThatThrownBy(() -> post(base + "/versions/" + v4 + "/approve", jimin, Map.of()))
			.isInstanceOf(HttpClientErrorException.Conflict.class);
	}

	@Test
	void otherTeamCannotApprove() {
		TeamInfo.Created team = team("우리승인팀");
		TeamInfo.Created other = team("남의승인팀");
		String jimin = memberKey(team, "지민");
		String outsider = memberKey(other, "남");
		send(jimin, "SessionStart", rule("CLAUDE.md", "a\n"));
		send(jimin, "Stop", rule("CLAUDE.md", "b\n"));
		List<?> history = get("/api/teams/" + team.id() + "/rules/history?path=CLAUDE.md", jimin, List.class);
		String v2 = (String) ((Map<?, ?>) history.getFirst()).get("id");

		assertThatThrownBy(
				() -> post("/api/teams/" + team.id() + "/rules/versions/" + v2 + "/approve", outsider, Map.of()))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		// 남의 팀 경로로 우리 버전을 승인하려 해도 찾을 수 없다
		assertThatThrownBy(
				() -> post("/api/teams/" + other.id() + "/rules/versions/" + v2 + "/approve", outsider, Map.of()))
			.isInstanceOf(HttpClientErrorException.NotFound.class);
		List<?> still = get("/api/teams/" + team.id() + "/rules/history?path=CLAUDE.md", jimin, List.class);
		assertThat(((Map<?, ?>) still.getFirst()).get("status")).isEqualTo("PENDING");
	}

	private Map<String, Object> rule(String path, String content) {
		return Map.of("path", path, "hash", "h", "content", content, "truncated", false);
	}

	private void send(String key, String event, Map<String, Object> ruleFile) {
		Map<?, ?> r = post("/v1/events", key, Map.of("eventId", UUID.randomUUID().toString(), "event", event,
				"sessionId", "s-" + UUID.randomUUID(), "occurredAt", Instant.now().toString(), "ruleFiles",
				List.of(ruleFile)));
		assertThat(r.get("accepted")).isEqualTo(1);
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

	private <T> T get(String path, String key, Class<T> type) {
		return http.get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + key).retrieve().body(type);
	}

	private Map<?, ?> post(String path, String key, Object body) {
		return http.post()
			.uri(path)
			.contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.body(body)
			.retrieve()
			.body(Map.class);
	}

}
