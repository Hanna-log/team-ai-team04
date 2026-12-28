package dev.teamai;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;

import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;
import dev.teamai.teamdata.TeamDataService;

import static org.assertj.core.api.Assertions.assertThat;

/** 팀 데이터 내보내기·삭제(ops/01): zip 내용, 삭제 예정 → 키 401 → 되살리기 → 30일 뒤 실제 삭제, 원문 보존 기간 정리. */
class TeamDataIntegrationTest extends OpsIntegrationSupport {

	@Autowired
	TeamDataService teamData;

	@Autowired
	JdbcClient sql;

	@Test
	void exportHasTeamDataButNoKeyHashesOrUnsharedPrompts() throws IOException {
		TeamInfo.Created team = createTeam("내보내기팀");
		MemberInfo jimin = addMember(team, "지민");
		String jiminKey = issueKey(team, jimin);
		String minsuKey = memberKey(team, "민수");
		send(jiminKey, "SessionStart", "s-export", Map.of("sharePrompts", true,
				"ruleFiles", List.of(Map.of("path", "AGENTS.md", "content", "규칙 내용\n"))));
		send(jiminKey, "UserPromptSubmit", "s-export", Map.of("sharePrompts", true, "prompt", "공유한 원문 문장"));
		// 공유를 끈 팀원은 원문을 보내지 않는다(훅). 서버에도 없다.
		send(minsuKey, "UserPromptSubmit", "s-minsu", Map.of("sharePrompts", false));
		ok(HttpMethod.POST, "/v1/sessions/s-export/summary", jiminKey, Map.of("summary", "내보내기 요약 문장"), Map.class);
		send(jiminKey, "HumanWork", "git-human-work", Map.of("agent", "git", "source", "git-hook", "changedFiles",
				List.of("src/Direct.java"), "commit",
				Map.of("hash", "e123456", "message", "feat: 직접 수정", "branch", "main", "files",
						List.of("src/Direct.java"))));
		Map<?, ?> card = ok(HttpMethod.POST, "/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", "내보낼 카드", "assigneeId", jimin.id()), Map.class);
		ok(HttpMethod.POST, "/api/cards/" + card.get("id") + "/comments", minsuKey, Map.of("body", "카드 대화 문장"),
				Map.class);

		Res res = call(HttpMethod.GET, "/api/teams/" + team.id() + "/export", team.teamKey(), null);
		assertThat(res.status()).isEqualTo(200);
		assertThat(res.headers().getFirst(HttpHeaders.CONTENT_DISPOSITION)).contains("attachment").contains(".zip");
		byte[] zip = http.get()
			.uri("/api/teams/" + team.id() + "/export")
			.header("X-Forwarded-For", ip)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.retrieve()
			.body(byte[].class);
		Map<String, String> files = unzip(zip);
		assertThat(files).containsKeys("team.json", "members.json", "sessions.json", "session-files.json",
				"prompts.json", "human-work.json", "cards.json", "card-comments.json", "card-activity.json",
				"reviews.json", "review-comments.json", "rules.json", "README.txt");
		assertThat(files.get("members.json")).contains("지민", "민수");
		assertThat(files.get("sessions.json")).contains("내보내기 요약 문장");
		assertThat(files.get("prompts.json")).contains("공유한 원문 문장");
		assertThat(files.get("human-work.json")).contains("src/Direct.java");
		assertThat(files.get("cards.json")).contains("내보낼 카드");
		assertThat(files.get("card-comments.json")).contains("카드 대화 문장");
		assertThat(files.get("rules.json")).contains("규칙 내용");
		String all = String.join("\n", files.values());
		assertThat(all).doesNotContain("key_hash", "token_hash", "key_prefix", "content_hash")
			.doesNotContain(team.teamKey(), jiminKey, minsuKey)
			.doesNotContain("tai_t_", "tai_m_");

		List<?> audit = ok(HttpMethod.GET, "/api/teams/" + team.id() + "/audit?action=TEAM_EXPORTED", team.teamKey(),
				null, List.class);
		// 위에서 두 번 받았다.
		assertThat(audit).hasSize(2);
	}

	@Test
	void onlyTheTeamKeyOfThatTeamCanExportOrDelete() {
		TeamInfo.Created team = createTeam("권한팀");
		String member = memberKey(team, "팀원");
		TeamInfo.Created other = createTeam("남팀");
		String base = "/api/teams/" + team.id();
		for (String key : List.of(member, other.teamKey())) {
			assertThat(call(HttpMethod.GET, base + "/export", key, null).status()).isEqualTo(403);
			assertThat(call(HttpMethod.POST, base + "/deletion", key, Map.of("confirmName", "x")).status()).isEqualTo(403);
			assertThat(call(HttpMethod.POST, base + "/records-reset", key, Map.of("confirmName", "x")).status())
				.isEqualTo(403);
			assertThat(call(HttpMethod.PUT, base + "/data-policy", key, Map.of("promptRetentionDays", 30)).status())
				.isEqualTo(403);
		}
		assertThat(call(HttpMethod.GET, base + "/data-policy", member, null).status()).isEqualTo(200);
		assertThat(call(HttpMethod.GET, base + "/data-policy", other.teamKey(), null).status()).isEqualTo(403);
		assertThat(call(HttpMethod.PUT, base + "/data-policy", team.teamKey(), Map.of("promptRetentionDays", 45))
			.status()).isEqualTo(400);
	}

	@Test
	void scheduledDeletionBlocksAllKeysUntilRestoredAndDeletesAfterThirtyDays() {
		TeamInfo.Created team = createTeam("삭제팀");
		String teamName = ok(HttpMethod.GET, "/api/me", team.teamKey(), null, Map.class).get("team") instanceof Map<?, ?> t
				? (String) t.get("name") : null;
		MemberInfo member = addMember(team, "떠날팀원");
		String memberKey = issueKey(team, member);
		send(memberKey, "SessionStart", "s-del", Map.of("sharePrompts", true));
		send(memberKey, "UserPromptSubmit", "s-del", Map.of("prompt", "지워질 원문"));
		String integration = (String) ok(HttpMethod.POST, "/api/teams/" + team.id() + "/integration-key",
				team.teamKey(), null, Map.class).get("key");
		TeamInfo.Created keep = createTeam("남는팀");
		String keepMember = memberKey(keep, "남는팀원");
		String base = "/api/teams/" + team.id();

		assertThat(call(HttpMethod.POST, base + "/deletion", team.teamKey(), Map.of("confirmName", "틀린 이름"))
			.status()).isEqualTo(400);
		Map<?, ?> policy = ok(HttpMethod.POST, base + "/deletion", team.teamKey(), Map.of("confirmName", teamName),
				Map.class);
		assertThat(policy.get("deletionScheduledAt")).isNotNull();
		assertThat(policy.get("deleteAfter")).isNotNull();

		// 모든 키가 바로 막힌다.
		assertThat(call(HttpMethod.GET, "/api/me", team.teamKey(), null).status()).isEqualTo(401);
		assertThat(call(HttpMethod.GET, "/api/me", memberKey, null).status()).isEqualTo(401);
		assertThat(call(HttpMethod.POST, "/v1/events", memberKey, Map.of("eventId", "e-" + UUID.randomUUID(), "event",
				"SessionStart", "sessionId", "s-x")).status()).isEqualTo(401);
		assertThat(call(HttpMethod.GET, "/v1/cards/1/pr-summary", integration, null).status()).isEqualTo(401);
		Res login = call(HttpMethod.POST, "/api/session", null, Map.of("key", team.teamKey()));
		assertThat(login.status()).isEqualTo(401);
		assertThat(login.body()).contains("TEAM_DELETION_SCHEDULED");
		// 다른 팀은 그대로다.
		assertThat(call(HttpMethod.GET, "/api/me", keepMember, null).status()).isEqualTo(200);

		// 되살리기: 틀린 키·개인 키는 401, 팀 키면 키가 다시 쓰인다.
		assertThat(call(HttpMethod.POST, "/api/team-restore", null, Map.of("key", memberKey)).status()).isEqualTo(401);
		assertThat(call(HttpMethod.POST, "/api/team-restore", null, Map.of("key", "tai_t_wrong")).status())
			.isEqualTo(401);
		assertThat(call(HttpMethod.POST, "/api/team-restore", null, Map.of("key", team.teamKey())).status())
			.isEqualTo(200);
		assertThat(call(HttpMethod.GET, "/api/me", team.teamKey(), null).status()).isEqualTo(200);
		assertThat(call(HttpMethod.GET, "/api/me", memberKey, null).status()).isEqualTo(200);
		List<?> restored = ok(HttpMethod.GET, base + "/audit?action=TEAM_RESTORED", team.teamKey(), null, List.class);
		assertThat(restored).hasSize(1);

		// 다시 삭제 예정 → 29일째는 남아 있고(되살릴 수 있음), 30일이 지나면 실제로 지운다.
		ok(HttpMethod.POST, base + "/deletion", team.teamKey(), Map.of("confirmName", teamName), Map.class);
		clock.advance(Duration.ofDays(29));
		teamData.deleteDueTeams();
		assertThat(count("team", "id", team.id())).isEqualTo(1);
		clock.advance(Duration.ofDays(1).plusMinutes(1));
		teamData.deleteDueTeams();
		// 지워졌는지는 공개 API로 볼 수 없으니(키가 막혀 있다) 부재 자체를 DB에서 확인한다.
		assertThat(count("team", "id", team.id())).isZero();
		for (String table : List.of("member", "agent_event", "agent_session", "audit_log", "web_session", "rule_version")) {
			assertThat(count(table, "team_id", team.id())).as(table).isZero();
		}
		assertThat(sql.sql("select count(*) from member_key where member_id = :m").param("m", member.id())
			.query(Integer.class).single()).isZero();
		assertThat(call(HttpMethod.POST, "/api/team-restore", null, Map.of("key", team.teamKey())).status())
			.isEqualTo(401);
		assertThat(call(HttpMethod.GET, "/api/me", keepMember, null).status()).isEqualTo(200);
	}

	@Test
	void resetClearsRecordsButKeepsMembersKeysAndSettings() {
		TeamInfo.Created team = createTeam("초기화팀");
		String teamName = (String) ((Map<?, ?>) ok(HttpMethod.GET, "/api/me", team.teamKey(), null, Map.class)
			.get("team")).get("name");
		MemberInfo member = addMember(team, "남을팀원");
		String memberKey = issueKey(team, member);
		TeamInfo.Created other = createTeam("안건드릴팀");
		String otherMember = memberKey(other, "남팀원");
		fillRecords(team, member, memberKey, "s-reset");
		send(otherMember, "SessionStart", "s-other", Map.of());
		String base = "/api/teams/" + team.id();
		ok(HttpMethod.PATCH, base + "/alerts", team.teamKey(), Map.of("rules", false), Map.class);
		List<String> records = List.of("agent_event", "agent_session", "work_card", "card_comment", "card_number_counter",
				"human_work", "rule_version");
		for (String table : records) {
			assertThat(count(table, "team_id", team.id())).as(table).isPositive();
		}

		assertThat(call(HttpMethod.POST, base + "/records-reset", team.teamKey(), Map.of("confirmName", "틀린 이름"))
			.status()).isEqualTo(400);
		assertThat(count("work_card", "team_id", team.id())).isPositive();
		assertThat(call(HttpMethod.POST, base + "/records-reset", team.teamKey(), Map.of("confirmName", teamName))
			.status()).isEqualTo(204);

		for (String table : records) {
			assertThat(count(table, "team_id", team.id())).as(table).isZero();
		}
		// 키·팀원·설정은 그대로고 다른 팀 기록도 남는다.
		assertThat(call(HttpMethod.GET, "/api/me", team.teamKey(), null).status()).isEqualTo(200);
		assertThat(call(HttpMethod.GET, "/api/me", memberKey, null).status()).isEqualTo(200);
		assertThat(count("member", "team_id", team.id())).isEqualTo(1);
		assertThat(ok(HttpMethod.GET, base + "/alerts", team.teamKey(), null, Map.class).get("rules")).isEqualTo(false);
		assertThat(count("agent_session", "team_id", other.id())).isEqualTo(1);
		// 감사 기록도 비우고 초기화했다는 한 줄만 남는다.
		List<?> audit = ok(HttpMethod.GET, base + "/audit", team.teamKey(), null, List.class);
		assertThat(audit).hasSize(1);
		assertThat(((Map<?, ?>) audit.getFirst()).get("action")).isEqualTo("TEAM_RECORDS_RESET");

		// 비운 뒤에도 바로 쓸 수 있고 카드 번호는 1번부터다.
		Map<?, ?> card = fillRecords(team, member, memberKey, "s-reset");
		assertThat(card.get("number")).isEqualTo(1);
		assertThat(count("agent_session", "team_id", team.id())).isEqualTo(1);
	}

	private Map<?, ?> fillRecords(TeamInfo.Created team, MemberInfo member, String memberKey, String session) {
		send(memberKey, "SessionStart", session,
				Map.of("ruleFiles", List.of(Map.of("path", "AGENTS.md", "content", "규칙\n"))));
		send(memberKey, "HumanWork", "git-human",
				Map.of("agent", "git", "source", "git-hook", "changedFiles", List.of("src/Direct.java")));
		Map<?, ?> card = ok(HttpMethod.POST, "/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", "카드", "assigneeId", member.id()), Map.class);
		ok(HttpMethod.POST, "/api/cards/" + card.get("id") + "/comments", memberKey, Map.of("body", "댓글"), Map.class);
		return card;
	}

	@Test
	void promptsOlderThanTheRetentionPeriodAreCleared() {
		TeamInfo.Created team = createTeam("보존팀");
		String key = memberKey(team, "원문팀원");
		send(key, "UserPromptSubmit", "s-r", Map.of("sharePrompts", true, "prompt", "오래된 원문"));
		Map<?, ?> policy = ok(HttpMethod.PUT, "/api/teams/" + team.id() + "/data-policy", team.teamKey(),
				Map.of("promptRetentionDays", 30), Map.class);
		assertThat(policy.get("promptRetentionDays")).isEqualTo(30);
		TeamInfo.Created forever = createTeam("무기한팀");
		String foreverKey = memberKey(forever, "무기한팀원");
		send(foreverKey, "UserPromptSubmit", "s-f", Map.of("sharePrompts", true, "prompt", "계속 둘 원문"));

		clock.advance(Duration.ofDays(31));
		send(key, "UserPromptSubmit", "s-r", Map.of("sharePrompts", true, "prompt", "새 원문"));
		teamData.clearExpiredPrompts();

		// 원문이 지워졌는지는 부재가 프라이버시 요구라 DB에서 확인한다(이벤트 행은 남는다).
		Map<String, Long> prompts = new HashMap<>();
		sql.sql("select coalesce(prompt, '(없음)') p, count(*) n from agent_event where team_id in (:a, :b) "
				+ "and event_type = 'UserPromptSubmit' group by 1")
			.param("a", team.id())
			.param("b", forever.id())
			.query((rs, i) -> prompts.put(rs.getString("p"), rs.getLong("n")))
			.list();
		assertThat(prompts).containsEntry("(없음)", 1L).containsEntry("새 원문", 1L).containsEntry("계속 둘 원문", 1L)
			.doesNotContainKey("오래된 원문");
	}

	private int count(String table, String column, UUID id) {
		return sql.sql("select count(*) from " + table + " where " + column + " = :id").param("id", id)
			.query(Integer.class).single();
	}

	private static Map<String, String> unzip(byte[] zip) throws IOException {
		Map<String, String> files = new HashMap<>();
		try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
			ZipEntry e;
			while ((e = in.getNextEntry()) != null) {
				files.put(e.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
			}
		}
		return files;
	}

}
