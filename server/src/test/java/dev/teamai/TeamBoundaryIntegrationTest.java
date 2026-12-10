package dev.teamai;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import dev.teamai.board.CardView;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 팀 경계 교차 점검: 한 팀의 키(팀 키·개인 키)로 다른 팀의 API를 부르면 모두 403이나 404여야 한다.
 * 새 API를 만들면 {@link #otherTeamApis} 목록에 더한다. 키를 다시 발급하면 옛 키는 바로 401이다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TeamBoundaryIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	record Call(HttpMethod method, String path, Object body) {
	}

	@Test
	void keysOfOneTeamCannotReachAnyApiOfAnotherTeam() {
		TeamInfo.Created a = createTeam("가팀");
		String aMemberKey = issueKey(a, addMember(a, "가팀원"));

		TeamInfo.Created b = createTeam("나팀");
		MemberInfo bMember = addMember(b, "나팀원");
		String bKey = issueKey(b, bMember);
		CardView bCard = call(HttpMethod.POST, "/api/teams/" + b.id() + "/cards", b.teamKey(),
				Map.of("title", "나팀 카드", "assigneeId", bMember.id()), CardView.class);
		String bSession = "b-" + UUID.randomUUID();
		call(HttpMethod.POST, "/v1/events", bKey, new IncomingEvent("e-" + bSession, "SessionStart", "claude-code",
				bSession, Instant.now(), null, null, null, null, null, null, null, null), Map.class);
		List<?> bSessions = call(HttpMethod.GET, "/api/teams/" + b.id() + "/sessions", b.teamKey(), null, List.class);
		Object bSessionRowId = ((Map<?, ?>) bSessions.getFirst()).get("id");
		Map<?, ?> bComment = call(HttpMethod.POST, "/api/cards/" + bCard.id() + "/comments", bKey,
				Map.of("body", "나팀 댓글"), Map.class);
		Object bCommentId = bComment.get("id");

		List<Call> otherTeamApis = List.of(
				// 팀·팀원·키
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/members", null),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/members", Map.of("name", "침입", "agent", "codex")),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/members/" + bMember.id() + "/keys", null),
				new Call(HttpMethod.PUT, "/api/teams/" + b.id() + "/members/" + bMember.id() + "/agent",
						Map.of("agent", "none")),
				new Call(HttpMethod.DELETE, "/api/teams/" + b.id() + "/members/" + bMember.id(), null),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/team-key", null),
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/integration-key", null),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/integration-key", null),
				new Call(HttpMethod.DELETE, "/api/teams/" + b.id() + "/integration-key", null),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/members/" + bMember.id() + "/key-file-downloaded",
						null),
				// 감사 기록·팀 데이터(ops/01)
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/audit", null),
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/audit?action=KEY_ISSUED", null),
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/data-policy", null),
				new Call(HttpMethod.PUT, "/api/teams/" + b.id() + "/data-policy", Map.of("promptRetentionDays", 30)),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/deletion", Map.of("confirmName", "나팀")),
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/export", null),
				// 관측
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/observability", null),
				new Call(HttpMethod.PUT, "/api/teams/" + b.id() + "/observability", Map.of("mode", "OFF")),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/observability/key", null),
				new Call(HttpMethod.DELETE, "/api/teams/" + b.id() + "/observability/key", null),
				// 조회: 세션·기록
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/record-status", null),
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/sessions", null),
				new Call(HttpMethod.GET, "/api/sessions/" + bSessionRowId, null),
				// 쓰기: 세션 요약
				new Call(HttpMethod.POST, "/v1/sessions/" + bSession + "/summary", Map.of("summary", "남의 요약")),
				// 카드(인수인계는 카드 조회·담당자 바꾸기에 실린다)
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/cards", null),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/cards", Map.of("title", "침입 카드")),
				new Call(HttpMethod.GET, "/api/cards/" + bCard.id(), null),
				new Call(HttpMethod.PATCH, "/api/cards/" + bCard.id() + "/status", Map.of("status", "DONE")),
				new Call(HttpMethod.PATCH, "/api/cards/" + bCard.id() + "/assignee", Map.of("assigneeId", bMember.id())),
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/cards/by-number/" + bCard.number() + "/pr-summary",
						null),
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/github", null),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/github/issues/search", Map.of("query", "work")),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/github/issues",
						Map.of("number", 1, "id", 1, "repositoryId", 1)),
				new Call(HttpMethod.POST, "/api/cards/" + bCard.id() + "/github/refresh", null),
				new Call(HttpMethod.DELETE, "/api/cards/" + bCard.id() + "/github", null),
				// 댓글
				new Call(HttpMethod.GET, "/api/cards/" + bCard.id() + "/thread", null),
				new Call(HttpMethod.POST, "/api/cards/" + bCard.id() + "/comments", Map.of("body", "침입 댓글")),
				new Call(HttpMethod.PATCH, "/api/comments/" + bCommentId, Map.of("body", "고침")),
				new Call(HttpMethod.DELETE, "/api/comments/" + bCommentId, null),
				// 지금 작업 중
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/working-now", null),
				// 기록 검색
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/search?q=나팀", null),
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/search?file=README.md&member=" + bMember.id(), null),
				// 홈(오늘)
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/home", null),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/home/done",
						Map.of("key", "mention:" + bCommentId)),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/home/overlaps/continue",
						Map.of("path", "README.md")),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/home/done/undo",
						Map.of("key", "mention:" + bCommentId)),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/home/overlaps/continue/undo",
						Map.of("undoIds", List.of(UUID.randomUUID()))),
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/members?current=true", null),
				// 알림 설정
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/alerts", null),
				new Call(HttpMethod.PATCH, "/api/teams/" + b.id() + "/alerts", Map.of("overlap", false)),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/alerts/test", null),
				// 다이제스트
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/digest", null),
				new Call(HttpMethod.PATCH, "/api/teams/" + b.id() + "/digest", Map.of("enabled", false)),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/digest/test", null),
				// 공용 규칙
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/rules", null),
				new Call(HttpMethod.GET, "/api/teams/" + b.id() + "/rules/history?path=CLAUDE.md", null),
				new Call(HttpMethod.POST, "/api/teams/" + b.id() + "/rules/versions/" + UUID.randomUUID() + "/approve",
						null));

		String aIntegrationKey = call(HttpMethod.POST, "/api/teams/" + a.id() + "/integration-key", a.teamKey(), null,
				TeamInfo.IntegrationKey.class)
			.key();
		for (String key : List.of(a.teamKey(), aMemberKey, aIntegrationKey)) {
			for (Call c : otherTeamApis) {
				assertThat(status(c, key)).as("%s %s", c.method(), c.path()).isIn(403, 404);
			}
		}
		// 가팀 연동 키로 나팀 브랜치 리뷰를 보내도 가팀 카드만 찾으므로 저장되지 않는다(가팀엔 카드가 없다).
		Map<?, ?> ignored = call(HttpMethod.POST, "/v1/reviews", aIntegrationKey,
				Map.of("prNumber", 1, "branch", "card-" + bCard.number() + "-x", "reviewId", 777001L, "author", "intruder",
						"state", "changes_requested", "body", "침입 리뷰"),
				Map.class);
		assertThat(ignored.get("ignored")).isEqualTo(true);
		assertThat(status(new Call(HttpMethod.GET, "/v1/cards/" + bCard.number() + "/pr-summary", null),
				aIntegrationKey))
			.isEqualTo(404);
		// 훅용 겹침 조회: 다른 팀 세션이면 404, 아직 없는 세션이면 빈 목록이다(훅이 세션 시작 전에도 부르기 때문).
		assertThat(status(new Call(HttpMethod.GET, "/v1/sessions/" + bSession + "/overlaps", null), aMemberKey))
			.isEqualTo(404);
		assertThat(call(HttpMethod.GET, "/v1/sessions/new-" + UUID.randomUUID() + "/overlaps", aMemberKey, null,
				List.class))
			.isEmpty();
		// 나팀 데이터는 그대로다.
		assertThat(call(HttpMethod.GET, "/api/cards/" + bCard.id() + "/thread", bKey, null, Map.class).toString())
			.contains("나팀 댓글")
			.doesNotContain("침입");
	}

	@Test
	void reissuedKeysMakeOldKeysUnauthorizedImmediately() {
		TeamInfo.Created team = createTeam("재발급팀");
		MemberInfo member = addMember(team, "재발급원");
		String oldMemberKey = issueKey(team, member);
		assertThat(status(new Call(HttpMethod.GET, "/api/me", null), oldMemberKey)).isEqualTo(200);

		String newMemberKey = issueKey(team, member);
		assertThat(status(new Call(HttpMethod.GET, "/api/me", null), oldMemberKey)).isEqualTo(401);
		assertThat(status(new Call(HttpMethod.POST, "/v1/events", new IncomingEvent("e-" + UUID.randomUUID(),
				"SessionStart", "claude-code", "s-" + UUID.randomUUID(), Instant.now(), null, null, null, null, null,
				null, null, null)), oldMemberKey)).isEqualTo(401);
		assertThat(status(new Call(HttpMethod.GET, "/api/me", null), newMemberKey)).isEqualTo(200);

		TeamInfo.Created reissued = call(HttpMethod.POST, "/api/teams/" + team.id() + "/team-key", team.teamKey(), null,
				TeamInfo.Created.class);
		assertThat(reissued.teamKey()).startsWith("tai_t_").isNotEqualTo(team.teamKey());
		assertThat(status(new Call(HttpMethod.GET, "/api/teams/" + team.id() + "/members", null), team.teamKey()))
			.isEqualTo(401);
		assertThat(status(new Call(HttpMethod.GET, "/api/teams/" + team.id() + "/members", null), reissued.teamKey()))
			.isEqualTo(200);
		// 개인 키는 팀 키를 다시 발급할 수 없다.
		assertThat(status(new Call(HttpMethod.POST, "/api/teams/" + team.id() + "/team-key", null), newMemberKey))
			.isEqualTo(403);
	}

	private int status(Call c, String key) {
		var spec = http.method(c.method()).uri(c.path()).header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		if (c.body() != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON).body(c.body());
		}
		return spec.exchange((req, res) -> res.getStatusCode().value());
	}

	private TeamInfo.Created createTeam(String name) {
		return call(HttpMethod.POST, "/api/teams", null, Map.of("name", name + "-" + UUID.randomUUID()),
				TeamInfo.Created.class);
	}

	private MemberInfo addMember(TeamInfo.Created team, String name) {
		return call(HttpMethod.POST, "/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", name, "agent", "claude-code"), MemberInfo.class);
	}

	private String issueKey(TeamInfo.Created team, MemberInfo member) {
		return call(HttpMethod.POST, "/api/teams/" + team.id() + "/members/" + member.id() + "/keys", team.teamKey(),
				null, TeamInfo.IssuedKey.class)
			.key();
	}

	private <T> T call(HttpMethod method, String path, String key, Object body, Class<T> type) {
		var spec = http.method(method).uri(path);
		if (key != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		}
		if (body != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		return spec.retrieve().body(type);
	}

}
