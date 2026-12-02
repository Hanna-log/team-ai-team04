package dev.teamai;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

import dev.teamai.team.AuditLog;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/** 감사 기록(ops/01): 동작마다 한 줄, 키 값 없음, 팀 키만 읽음, 다른 팀 불가, 종류 거르기, IP 앞부분, 90일 정리, 틀린 키 잠금. */
class AuditLogIntegrationTest extends OpsIntegrationSupport {

	@Autowired
	AuditLog auditLog;

	@Test
	void eachActionLeavesOneLineWithoutAnyKeyValue() {
		TeamInfo.Created team = createTeam("감사팀");
		MemberInfo jimin = addMember(team, "지민");
		String jiminKey1 = issueKey(team, jimin);
		String jiminKey2 = issueKey(team, jimin);
		MemberInfo minsu = addMember(team, "민수");
		String minsuKey = issueKey(team, minsu);
		String base = "/api/teams/" + team.id();
		assertThat(call(HttpMethod.POST, base + "/members/" + jimin.id() + "/key-file-downloaded", team.teamKey(), null)
			.status()).isEqualTo(204);
		Map<?, ?> integration = ok(HttpMethod.POST, base + "/integration-key", team.teamKey(), null, Map.class);
		call(HttpMethod.DELETE, base + "/integration-key", team.teamKey(), null);

		// 공용 규칙 승인: 지민의 기준 뒤 민수가 바꾸고 지민이 승인한다.
		send(jiminKey2, "SessionStart", "s-j", Map.of("ruleFiles", List.of(Map.of("path", "AGENTS.md", "content", "a\n"))));
		send(minsuKey, "Stop", "s-m", Map.of("ruleFiles", List.of(Map.of("path", "AGENTS.md", "content", "b\n"))));
		List<?> history = ok(HttpMethod.GET, base + "/rules/history?path=AGENTS.md", jiminKey2, null, List.class);
		String pending = (String) ((Map<?, ?>) history.getFirst()).get("id");
		ok(HttpMethod.POST, base + "/rules/versions/" + pending + "/approve", jiminKey2, null, Map.class);

		// 원문 공유: 처음 켜면 남고, 같은 값이면 다시 남지 않고, 끄면 남는다.
		send(minsuKey, "UserPromptSubmit", "s-m", Map.of("sharePrompts", true));
		send(minsuKey, "UserPromptSubmit", "s-m", Map.of("sharePrompts", true));
		send(minsuKey, "UserPromptSubmit", "s-m", Map.of("sharePrompts", false));

		ok(HttpMethod.PUT, base + "/data-policy", team.teamKey(), Map.of("promptRetentionDays", 90), Map.class);
		TeamInfo.Created reissued = ok(HttpMethod.POST, base + "/team-key", team.teamKey(), null, TeamInfo.Created.class);
		call(HttpMethod.DELETE, base + "/members/" + minsu.id(), reissued.teamKey(), null);

		Res res = call(HttpMethod.GET, base + "/audit", reissued.teamKey(), null);
		assertThat(res.status()).isEqualTo(200);
		List<Map<?, ?>> rows = list(res);
		assertThat(rows.stream().map(r -> (String) r.get("action")).toList()).containsSubsequence(
				"MEMBER_REMOVED", "TEAM_KEY_REISSUED", "PROMPT_RETENTION_CHANGED", "SHARE_PROMPTS_CHANGED",
				"SHARE_PROMPTS_CHANGED", "RULE_APPROVED", "INTEGRATION_KEY_REVOKED", "INTEGRATION_KEY_ISSUED",
				"KEY_FILE_DOWNLOADED", "KEY_ISSUED", "MEMBER_ADDED", "KEY_REISSUED", "KEY_ISSUED", "MEMBER_ADDED");
		assertThat(rows.stream().map(r -> (String) r.get("action")).filter("SHARE_PROMPTS_CHANGED"::equals)).hasSize(2);
		assertThat(rows).anySatisfy(r -> assertThat(r.get("action")).isEqualTo("KEY_REVOKED"));
		Map<?, ?> approved = rows.stream().filter(r -> "RULE_APPROVED".equals(r.get("action"))).findFirst().orElseThrow();
		assertThat(approved.get("actorKind")).isEqualTo("MEMBER");
		assertThat(approved.get("actorName")).isEqualTo("지민");
		assertThat(approved.get("target")).isEqualTo("AGENTS.md");
		Map<?, ?> download = rows.stream().filter(r -> "KEY_FILE_DOWNLOADED".equals(r.get("action"))).findFirst()
			.orElseThrow();
		assertThat(download.get("actorName")).isEqualTo("팀 키");
		assertThat(download.get("target")).isEqualTo("지민");
		assertThat(download.get("detail")).isEqualTo("발급 화면에서 받음");
		// IP는 앞부분만 남는다.
		String prefix = ip.substring(0, ip.lastIndexOf('.')) + ".x";
		assertThat(rows).allSatisfy(r -> assertThat(r.get("ipPrefix")).isEqualTo(prefix));
		// 키 값은 어디에도 없다.
		assertThat(res.body()).doesNotContain(team.teamKey(), reissued.teamKey(), jiminKey1, jiminKey2, minsuKey,
				(String) integration.get("key"), ip);
		assertThat(res.body()).doesNotContain("tai_t_", "tai_m_", "tai_i_");

		// 종류 거르기
		List<Map<?, ?>> only = list(call(HttpMethod.GET, base + "/audit?action=KEY_REISSUED", reissued.teamKey(), null));
		assertThat(only).hasSize(1).allSatisfy(r -> assertThat(r.get("target")).isEqualTo("지민"));
		assertThat(call(HttpMethod.GET, base + "/audit?action=NOPE", reissued.teamKey(), null).status()).isEqualTo(400);
	}

	@Test
	void onlyTheTeamKeyOfThatTeamCanReadTheAuditLog() {
		TeamInfo.Created team = createTeam("읽기팀");
		String member = memberKey(team, "팀원");
		TeamInfo.Created other = createTeam("남의팀");
		String base = "/api/teams/" + team.id();
		assertThat(call(HttpMethod.GET, base + "/audit", member, null).status()).isEqualTo(403);
		assertThat(call(HttpMethod.GET, base + "/audit?action=NOPE", member, null).status()).isEqualTo(403);
		assertThat(call(HttpMethod.GET, base + "/audit", other.teamKey(), null).status()).isEqualTo(403);
		assertThat(call(HttpMethod.GET, base + "/audit", null, null).status()).isEqualTo(401);
		assertThat(call(HttpMethod.POST, base + "/members/" + UUID.randomUUID() + "/key-file-downloaded", member, null)
			.status()).isEqualTo(403);
	}

	@Test
	void entriesOlderThanNinetyDaysAreDeleted() {
		TeamInfo.Created team = createTeam("정리팀");
		addMember(team, "옛일");
		clock.advance(Duration.ofDays(91));
		addMember(team, "새일");
		auditLog.deleteExpired();
		List<Map<?, ?>> rows = list(call(HttpMethod.GET, "/api/teams/" + team.id() + "/audit", team.teamKey(), null));
		assertThat(rows.stream().map(r -> (Object) r.get("target")).toList()).containsExactly("새일");
	}

	@Test
	void wrongKeyLockIsRecordedForTeamsThatLoggedInFromThatPlace() {
		TeamInfo.Created team = createTeam("잠금팀");
		TeamInfo.Created elsewhere = createTeam("딴곳팀");
		assertThat(call(HttpMethod.POST, "/api/session", null, Map.of("key", team.teamKey())).status()).isEqualTo(204);
		for (int i = 0; i < 10; i++) {
			call(HttpMethod.POST, "/api/session", null, Map.of("key", "tai_m_wrong" + UUID.randomUUID()));
		}
		assertThat(call(HttpMethod.GET, "/api/me", team.teamKey(), null).status()).isEqualTo(429);
		String locked = ip;
		ip = "198.18.0." + (int) (Math.random() * 200 + 2);
		List<Map<?, ?>> rows = list(call(HttpMethod.GET, "/api/teams/" + team.id() + "/audit?action=LOGIN_LOCKED",
				team.teamKey(), null));
		assertThat(rows).hasSize(1);
		assertThat(rows.getFirst().get("actorKind")).isEqualTo("SYSTEM");
		assertThat(rows.getFirst().get("ipPrefix")).isEqualTo(locked.substring(0, locked.lastIndexOf('.')) + ".x");
		Set<Object> elsewhereActions = list(call(HttpMethod.GET, "/api/teams/" + elsewhere.id() + "/audit",
				elsewhere.teamKey(), null)).stream().map(r -> (Object) r.get("action")).collect(Collectors.toSet());
		assertThat(elsewhereActions).doesNotContain("LOGIN_LOCKED");
	}

	private static List<Map<?, ?>> list(Res res) {
		assertThat(res.status()).isEqualTo(200);
		try {
			return List.of(tools.jackson.databind.json.JsonMapper.builder().build().readValue(res.body(), Map[].class));
		}
		catch (RuntimeException e) {
			throw new AssertionError(res.body(), e);
		}
	}

}
