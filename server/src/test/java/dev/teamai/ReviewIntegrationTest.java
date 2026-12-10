package dev.teamai;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import dev.teamai.board.BoardDigest;
import dev.teamai.board.CardThread;
import dev.teamai.board.CardView;
import dev.teamai.board.ReviewService;
import dev.teamai.digest.DigestComposer;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/** 연동 키(발급·재발급·폐기·권한)와 PR 리뷰(저장·카드 대화·다음 AI 세션의 고칠 것·매일 요약 수). */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReviewIntegrationTest {

	@LocalServerPort
	int port;

	@Autowired
	ReviewService reviews;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void integrationKeyIsIssuedByTeamKeyOnlyAndReissueOrRevokeKillsOldKey() {
		TeamInfo.Created team = team("연동팀");
		String memberKey = memberKey(team, "팀원");
		card(team, "카드");
		assertThat(status(HttpMethod.POST, "/api/teams/" + team.id() + "/integration-key", memberKey, null))
			.isEqualTo(403);

		TeamInfo.IntegrationKey first = call(HttpMethod.POST, "/api/teams/" + team.id() + "/integration-key",
				team.teamKey(), null, TeamInfo.IntegrationKey.class);
		assertThat(first.key()).startsWith("tai_i_");
		TeamInfo.IntegrationKey shown = call(HttpMethod.GET, "/api/teams/" + team.id() + "/integration-key",
				team.teamKey(), null, TeamInfo.IntegrationKey.class);
		assertThat(shown.active()).isTrue();
		assertThat(shown.key()).isNull();
		assertThat(shown.keyPrefix()).isEqualTo(first.key().substring(0, 10));
		assertThat(status(HttpMethod.GET, "/v1/cards/1/pr-summary", first.key(), null)).isEqualTo(200);

		TeamInfo.IntegrationKey second = call(HttpMethod.POST, "/api/teams/" + team.id() + "/integration-key",
				team.teamKey(), null, TeamInfo.IntegrationKey.class);
		assertThat(status(HttpMethod.GET, "/v1/cards/1/pr-summary", first.key(), null)).isEqualTo(401);
		assertThat(status(HttpMethod.GET, "/v1/cards/1/pr-summary", second.key(), null)).isEqualTo(200);

		assertThat(status(HttpMethod.DELETE, "/api/teams/" + team.id() + "/integration-key", team.teamKey(), null))
			.isEqualTo(204);
		assertThat(status(HttpMethod.GET, "/v1/cards/1/pr-summary", second.key(), null)).isEqualTo(401);
		assertThat(call(HttpMethod.GET, "/api/teams/" + team.id() + "/integration-key", team.teamKey(), null,
				TeamInfo.IntegrationKey.class)
			.active()).isFalse();
	}

	@Test
	void integrationKeyOnlyReadsPrSummaryAndSendsReviews() {
		TeamInfo.Created team = team("권한팀");
		MemberInfo m = member(team, "권한원");
		CardView card = card(team, "카드");
		String key = integrationKey(team);
		assertThat(status(HttpMethod.GET, "/v1/cards/" + card.number() + "/pr-summary", key, null)).isEqualTo(200);
		assertThat(status(HttpMethod.POST, "/v1/reviews", key, review(card, 1L, "a", "commented", "좋아요")))
			.isEqualTo(200);
		List<String[]> forbidden = List.of(new String[] { "GET", "/api/me" },
				new String[] { "GET", "/api/teams/" + team.id() + "/members" },
				new String[] { "POST", "/api/teams/" + team.id() + "/members/" + m.id() + "/keys" },
				new String[] { "POST", "/api/teams/" + team.id() + "/team-key" },
				new String[] { "POST", "/api/teams/" + team.id() + "/integration-key" },
				new String[] { "GET", "/api/teams/" + team.id() + "/cards" },
				new String[] { "GET", "/api/cards/" + card.id() + "/thread" },
				new String[] { "GET", "/api/teams/" + team.id() + "/cards/by-number/1/pr-summary" },
				new String[] { "GET", "/api/teams/" + team.id() + "/sessions" },
				new String[] { "GET", "/api/teams/" + team.id() + "/digest" },
				new String[] { "GET", "/api/teams/" + team.id() + "/rules" },
				new String[] { "GET", "/v1/overlap-watch" });
		for (String[] c : forbidden) {
			assertThat(status(HttpMethod.valueOf(c[0]), c[1], key, null)).as("%s %s", c[0], c[1]).isEqualTo(403);
		}
		assertThat(status(HttpMethod.POST, "/api/session", null, Map.of("key", key))).isIn(401, 403);
		// 팀 키·개인 키로는 리뷰를 보낼 수 없다.
		assertThat(status(HttpMethod.POST, "/v1/reviews", team.teamKey(), review(card, 2L, "a", "commented", "x")))
			.isEqualTo(403);
		// 옛 Action(팀 키)으로 PR 요약 읽기는 당분간 된다.
		assertThat(status(HttpMethod.GET, "/v1/cards/" + card.number() + "/pr-summary", team.teamKey(), null))
			.isEqualTo(200);
	}

	@Test
	void reviewsAreStoredOnceMaskedAndShownInThreadAndNextSession() {
		TeamInfo.Created team = team("리뷰팀");
		MemberInfo m = member(team, "예준");
		String memberKey = issue(team, m);
		CardView card = card(team, "로그인");
		String key = integrationKey(team);

		// 카드 번호가 없거나 없는 카드면 무시(200)
		Map<?, ?> noCard = call(HttpMethod.POST, "/v1/reviews", key, Map.of("prNumber", 3, "branch", "main",
				"reviewId", 10L, "author", "a", "state", "approved"), Map.class);
		assertThat(noCard.get("ignored")).isEqualTo(true);
		Map<?, ?> missing = call(HttpMethod.POST, "/v1/reviews", key, Map.of("prNumber", 3, "branch", "card-999-x",
				"reviewId", 11L, "author", "a", "state", "approved"), Map.class);
		assertThat(missing.get("ignored")).isEqualTo(true);

		// 이 팀원의 이 카드 세션이 끝난 뒤의 리뷰만 '고칠 것'에 들어간다.
		Instant t = Instant.now().minusSeconds(3600);
		Map<String, Object> old = review(card, 20L, "seoyeon", "changes_requested", "옛 수정 요청");
		old.put("submittedAt", t.toString());
		call(HttpMethod.POST, "/v1/reviews", key, old, Map.class);
		String s = "rv-" + UUID.randomUUID();
		call(HttpMethod.POST, "/v1/events", memberKey, new IncomingEvent("a-" + s, "SessionStart", "claude-code", s,
				t.plusSeconds(60), null, null, null, null, "startup", null, null, null, card.id().toString()), Map.class);
		call(HttpMethod.POST, "/v1/events", memberKey, new IncomingEvent("b-" + s, "SessionEnd", "claude-code", s,
				t.plusSeconds(120), null, null, null, null, null, null, null, null, card.id().toString()), Map.class);

		Map<String, Object> changes = review(card, 30L, "seoyeon", "changes_requested",
				"토큰 검사 다시 봐 주세요 ghp_abcdefghijklmnopqrstuvwxyz0123456789AB");
		changes.put("comments", List.of(Map.of("id", 301L, "path", "src/A.java", "line", 12, "body", "null 검사 필요"),
				Map.of("id", 302L, "path", "src/B.java", "line", 3, "body", "가나 ".repeat(1700))));
		Map<?, ?> first = call(HttpMethod.POST, "/v1/reviews", key, changes, Map.class);
		assertThat(first.get("stored")).isEqualTo(3);
		Map<?, ?> again = call(HttpMethod.POST, "/v1/reviews", key, changes, Map.class);
		assertThat(again.get("stored")).isEqualTo(0);
		Map<String, Object> bot = review(card, 40L, "coderabbitai[bot]", "commented", "자동 리뷰");
		bot.put("authorType", "Bot");
		call(HttpMethod.POST, "/v1/reviews", key, bot, Map.class);
		// pull_request_review_comment로 온 줄 의견(같은 리뷰 id) 하나 더
		Map<String, Object> line = review(card, 30L, "seoyeon", "commented", null);
		line.put("comments", List.of(Map.of("id", 303L, "path", "src/C.java", "line", 9, "body", "이름 바꿔 주세요")));
		assertThat(call(HttpMethod.POST, "/v1/reviews", key, line, Map.class).get("stored")).isEqualTo(1);

		CardThread thread = call(HttpMethod.GET, "/api/cards/" + card.id() + "/thread", team.teamKey(), null,
				CardThread.class);
		List<CardThread.Review> rs = thread.items().stream().filter(i -> CardThread.REVIEW.equals(i.kind()))
			.map(CardThread.Item::review).toList();
		assertThat(rs).extracting(CardThread.Review::author).containsExactly("seoyeon", "seoyeon", "coderabbitai[bot]");
		CardThread.Review cr = rs.get(1);
		assertThat(cr.state()).isEqualTo("CHANGES_REQUESTED");
		assertThat(cr.bot()).isFalse();
		assertThat(cr.body()).contains("[REDACTED]").doesNotContain("ghp_abc");
		assertThat(cr.comments()).hasSize(3);
		assertThat(cr.comments().get(1).body()).hasSize(ReviewService.MAX_BODY);
		assertThat(cr.prUrl()).isEqualTo("https://github.com/o/r/pull/5");
		assertThat(rs.get(2).bot()).isTrue();

		CardView forNext = call(HttpMethod.GET, "/api/cards/" + card.id(), memberKey, null, CardView.class);
		assertThat(forNext.reviewTodos()).extracting(CardThread.ReviewTodo::body)
			.anyMatch(b -> b.startsWith("토큰 검사"))
			.contains("null 검사 필요", "이름 바꿔 주세요")
			.doesNotContain("옛 수정 요청", "자동 리뷰");
		assertThat(call(HttpMethod.GET, "/api/cards/" + card.id(), team.teamKey(), null, CardView.class).reviewTodos())
			.isNull();

		// 다른 팀 키로는 이 카드 대화를 볼 수 없다(교차 점검은 TeamBoundaryIntegrationTest).
		TeamInfo.Created other = team("남의팀");
		assertThat(status(HttpMethod.GET, "/api/cards/" + card.id() + "/thread", other.teamKey(), null)).isIn(403, 404);

		// 매일 요약: 리뷰 수와 수정 요청 수
		BoardDigest.ReviewCount count = reviews.reviewCountSince(team.id(), Instant.now().minusSeconds(86400));
		assertThat(count).isEqualTo(new BoardDigest.ReviewCount(3, 2));
		assertThat(String.join("\n", DigestComposer.compose("리뷰팀", LocalDate.now(), List.of(), List.of(), List.of(),
				List.of(), count)))
			.contains("**PR 리뷰**", "받은 리뷰 3개, 수정 요청 2개");
		assertThat(reviews.reviewCountSince(other.id(), Instant.now().minusSeconds(86400)))
			.isEqualTo(BoardDigest.ReviewCount.NONE);
	}

	private Map<String, Object> review(CardView card, long id, String author, String state, String body) {
		Map<String, Object> m = new java.util.HashMap<>();
		m.put("prNumber", 5);
		m.put("prUrl", "https://github.com/o/r/pull/5");
		m.put("branch", "feature/card-" + card.number() + "-login");
		m.put("reviewId", id);
		m.put("author", author);
		m.put("authorType", "User");
		m.put("state", state);
		if (body != null) {
			m.put("body", body);
		}
		m.put("submittedAt", Instant.now().toString());
		return m;
	}

	private TeamInfo.Created team(String name) {
		return call(HttpMethod.POST, "/api/teams", null, Map.of("name", name + "-" + UUID.randomUUID()),
				TeamInfo.Created.class);
	}

	private MemberInfo member(TeamInfo.Created team, String name) {
		return call(HttpMethod.POST, "/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", name, "agent", "claude-code"), MemberInfo.class);
	}

	private String issue(TeamInfo.Created team, MemberInfo m) {
		return call(HttpMethod.POST, "/api/teams/" + team.id() + "/members/" + m.id() + "/keys", team.teamKey(), null,
				TeamInfo.IssuedKey.class)
			.key();
	}

	private String memberKey(TeamInfo.Created team, String name) {
		return issue(team, member(team, name));
	}

	private String integrationKey(TeamInfo.Created team) {
		return call(HttpMethod.POST, "/api/teams/" + team.id() + "/integration-key", team.teamKey(), null,
				TeamInfo.IntegrationKey.class)
			.key();
	}

	private CardView card(TeamInfo.Created team, String title) {
		return call(HttpMethod.POST, "/api/teams/" + team.id() + "/cards", team.teamKey(), Map.of("title", title),
				CardView.class);
	}

	private int status(HttpMethod method, String path, String key, Object body) {
		var spec = http.method(method).uri(path);
		if (key != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		}
		if (body != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		return spec.exchange((req, res) -> res.getStatusCode().value());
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
