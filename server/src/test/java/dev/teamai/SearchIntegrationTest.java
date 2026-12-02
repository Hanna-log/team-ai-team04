package dev.teamai;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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
import org.springframework.web.util.UriComponentsBuilder;

import dev.teamai.board.CardView;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.search.SearchView;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 기록 검색(search/01): 종류별 찾기, 파일·사람·종류·기간 거르기, 나간 팀원, 공유하지 않은 원문 제외, 팀 경계, 커서, 쿼리 수.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class SearchIntegrationTest {

	@LocalServerPort
	int port;

	@Autowired
	EntityManagerFactory entityManagerFactory;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	/** 한 팀의 기록 묶음: 예준의 AI 세션(카드 연결)·공유 원문, 서준의 직접 작업·댓글, 리뷰, 예준 → 서준 인수인계. */
	record Fixture(TeamInfo.Created team, MemberInfo yejun, MemberInfo seojun, String yejunKey, String seojunKey,
			CardView card, String sessionId) {
	}

	private Fixture fixture(String teamName) {
		TeamInfo.Created team = createTeam(teamName);
		MemberInfo yejun = addMember(team, "김예준");
		MemberInfo seojun = addMember(team, "서준");
		String yejunKey = issueKey(team, yejun);
		String seojunKey = issueKey(team, seojun);
		CardView card = call(HttpMethod.POST, "/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", "로그인 토큰 재발급", "assigneeId", yejun.id(), "fileScope", List.of("src/auth/**")),
				CardView.class);

		String sid = "s-" + UUID.randomUUID();
		event(yejunKey, "SessionStart", sid, null, null, card.id());
		event(yejunKey, "UserPromptSubmit", sid, "토큰 재발급 엔드포인트 만들어줘", null, null);
		event(yejunKey, "Stop", sid, null, List.of("src/auth/TokenService.java", "src/auth/TokenController.java"), null);
		call(HttpMethod.POST, "/v1/sessions/" + sid + "/summary", yejunKey,
				Map.of("structured", Map.of("headline", "토큰 재발급 API 추가", "status", "done", "done",
						List.of("재발급 엔드포인트와 만료 검사"), "decisions", List.of("리프레시 토큰은 httpOnly 쿠키에 둔다 — XSS 때문"),
						"headsUp", List.of(), "remaining", List.of("로그아웃 때 토큰 지우기"))),
				Map.class);

		commit(seojunKey, "a1b2c3d", "로그인 화면 문구 수정", List.of("web/src/Login.tsx"));
		call(HttpMethod.POST, "/api/cards/" + card.id() + "/comments", seojunKey,
				Map.of("body", "@김예준 #" + card.number() + " 재발급 만료 시간은 정했나요?"), Map.class);

		String integrationKey = call(HttpMethod.POST, "/api/teams/" + team.id() + "/integration-key", team.teamKey(),
				null, TeamInfo.IntegrationKey.class)
			.key();
		Map<String, Object> review = new HashMap<>();
		review.put("prNumber", 7);
		review.put("prUrl", "https://github.com/o/r/pull/7");
		review.put("branch", "feature/card-" + card.number() + "-token");
		review.put("reviewId", 9001L);
		review.put("author", "seoyeon");
		review.put("authorType", "User");
		review.put("state", "changes_requested");
		review.put("body", "재발급 실패 테스트도 넣어 주세요");
		review.put("submittedAt", Instant.now().toString());
		review.put("comments",
				List.of(Map.of("id", 9101L, "path", "src/auth/TokenService.java", "line", 42, "body", "만료 검사 순서 확인")));
		call(HttpMethod.POST, "/v1/reviews", integrationKey, review, Map.class);

		call(HttpMethod.PATCH, "/api/cards/" + card.id() + "/assignee", team.teamKey(),
				Map.of("assigneeId", seojun.id()), CardView.class);
		return new Fixture(team, yejun, seojun, yejunKey, seojunKey, card, sid);
	}

	@Test
	void findsEveryKindByKoreanPartialMatchWithHighlightRanges() {
		Fixture f = fixture("검색팀");

		SearchView all = search(f.team(), f.seojunKey(), Map.of("q", "재발급"));
		assertThat(all.items()).extracting(SearchView.Hit::kind)
			.contains("session", "prompt", "card", "comment", "review", "handoff")
			.doesNotContain("commit");
		assertThat(all.items()).extracting(SearchView.Hit::at).isSortedAccordingTo(java.util.Comparator.reverseOrder());

		SearchView.Hit session = hit(all, "session");
		assertThat(session.title()).isEqualTo("토큰 재발급 API 추가");
		assertThat(session.memberName()).isEqualTo("김예준");
		assertThat(session.field()).isEqualTo("headline");
		assertThat(session.target().sessionPk()).isNotNull();
		assertThat(session.target().cardNumber()).isEqualTo(f.card().number());
		assertThat(highlighted(session)).containsOnly("재발급");
		assertThat(session.fileCount()).isEqualTo(2);

		SearchView.Hit handoff = hit(all, "handoff");
		assertThat(handoff.memberName()).isEqualTo("서준");
		assertThat(handoff.actor()).isEqualTo("김예준");
		assertThat(handoff.target().cardId()).isEqualTo(f.card().id());

		SearchView.Hit review = hit(all, "review");
		assertThat(review.actor()).isEqualTo("seoyeon");
		assertThat(review.memberId()).isNull();
		assertThat(review.target().prNumber()).isEqualTo(7);

		// 낱말 가운데만 쳐도(형태소 없이 부분 일치) 찾는다.
		assertThat(search(f.team(), f.seojunKey(), Map.of("q", "발급")).items()).extracting(SearchView.Hit::kind)
			.contains("session", "card");

		// 결정과 이유 칸에서 찾으면 그 칸 이름과 앞뒤 조각을 준다.
		SearchView.Hit decision = hit(search(f.team(), f.team().teamKey(), Map.of("q", "쿠키")), "session");
		assertThat(decision.field()).isEqualTo("decisions");
		assertThat(decision.snippet()).contains("httpOnly 쿠키");
		assertThat(highlighted(decision)).containsOnly("쿠키");

		// 바뀐 파일 경로로 찾으면 세션(칸 = 파일)과 그 파일의 줄 의견이 나온다. 대소문자는 가리지 않는다.
		SearchView byPath = search(f.team(), f.seojunKey(), Map.of("q", "tokenservice"));
		assertThat(hit(byPath, "session").field()).isEqualTo("file");
		assertThat(hit(byPath, "session").files()).first().isEqualTo("src/auth/TokenService.java");
		assertThat(hit(byPath, "review").field()).isEqualTo("file");

		// 직접 작업은 커밋 메시지와 파일로 찾는다.
		SearchView.Hit commit = hit(search(f.team(), f.seojunKey(), Map.of("q", "문구")), "commit");
		assertThat(commit.title()).isEqualTo("로그인 화면 문구 수정");
		assertThat(commit.target().commitHash()).isEqualTo("a1b2c3d");
		assertThat(commit.files()).containsExactly("web/src/Login.tsx");

		// 낱말이 여럿이면 모두 든 기록만.
		assertThat(search(f.team(), f.seojunKey(), Map.of("q", "토큰 쿠키")).items()).extracting(SearchView.Hit::kind)
			.containsExactly("session");
		// %와 _는 글자 그대로 찾는다.
		assertThat(search(f.team(), f.seojunKey(), Map.of("q", "%")).items()).isEmpty();
		assertThat(search(f.team(), f.seojunKey(), Map.of("q", "_")).items()).isEmpty();
	}

	@Test
	void filtersByFileMemberKindAndPeriodIncludingLeftMember() {
		Fixture f = fixture("거르기팀");

		assertThat(kinds(search(f.team(), f.seojunKey(), Map.of("file", "src/auth/**"))))
			.contains("session", "review", "card")
			.doesNotContain("commit", "comment", "handoff", "prompt");
		assertThat(kinds(search(f.team(), f.seojunKey(), Map.of("file", "Login.tsx")))).containsExactly("commit");
		assertThat(kinds(search(f.team(), f.seojunKey(), Map.of("file", "auth/*.java", "kind", "session"))))
			.containsExactly("session");
		assertThat(search(f.team(), f.seojunKey(), Map.of("file", "src/*.java")).items()).isEmpty();

		// 사람: 서준의 직접 작업·댓글, 서준이 넘겨받은 인수인계와 지금 맡은 카드. 리뷰(GitHub 아이디)는 빠진다.
		assertThat(kinds(search(f.team(), f.seojunKey(), Map.of("member", f.seojun().id().toString()))))
			.contains("commit", "comment", "handoff", "card")
			.doesNotContain("session", "review");
		// 종류
		assertThat(kinds(search(f.team(), f.seojunKey(), Map.of("q", "재발급", "kind", "comment,handoff"))))
			.containsExactlyInAnyOrder("comment", "handoff");
		// 기간(한국 시간 날짜)
		LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
		assertThat(search(f.team(), f.seojunKey(), Map.of("q", "재발급", "from", today.toString(), "to", today.toString()))
			.items()).isNotEmpty();
		assertThat(search(f.team(), f.seojunKey(), Map.of("q", "재발급", "from", today.plusDays(1).toString())).items())
			.isEmpty();
		assertThat(search(f.team(), f.seojunKey(), Map.of("q", "재발급", "to", today.minusDays(1).toString())).items())
			.isEmpty();

		// 서준을 내보내도 서준의 기록은 '나간 팀원'으로 찾힌다.
		assertThat(status(HttpMethod.DELETE, "/api/teams/" + f.team().id() + "/members/" + f.seojun().id(),
				f.team().teamKey()))
			.isEqualTo(204);
		SearchView left = search(f.team(), f.yejunKey(), Map.of("member", f.seojun().id().toString(), "kind", "commit"));
		assertThat(left.items()).singleElement().satisfies(h -> {
			assertThat(h.memberName()).isEqualTo("서준");
			assertThat(h.memberLeft()).isTrue();
		});
		assertThat(hit(search(f.team(), f.yejunKey(), Map.of("q", "재발급")), "session").memberLeft()).isFalse();
	}

	@Test
	void searchesOnlySharedPromptsAndNeverAnotherTeam() {
		Fixture f = fixture("원문팀");
		// 원문 공유를 끈 팀원의 훅은 원문 없이 UserPromptSubmit만 보낸다 → 서버에 원문이 없어 본인 키로도 찾히지 않는다.
		String quiet = "q-" + UUID.randomUUID();
		event(f.yejunKey(), "SessionStart", quiet, null, null, null);
		event(f.yejunKey(), "UserPromptSubmit", quiet, null, null, null);
		call(HttpMethod.POST, "/v1/sessions/" + quiet + "/summary", f.yejunKey(),
				Map.of("summary", "비밀번호 해시 알고리즘 교체"), Map.class);
		SearchView own = search(f.team(), f.yejunKey(), Map.of("q", "비밀번호"));
		assertThat(kinds(own)).containsExactly("session");

		// 공유한 원문은 같은 팀의 다른 팀원과 팀 키 모두 찾는다.
		for (String key : List.of(f.seojunKey(), f.team().teamKey(), f.yejunKey())) {
			SearchView.Hit prompt = hit(search(f.team(), key, Map.of("q", "엔드포인트", "kind", "prompt")), "prompt");
			assertThat(prompt.snippet()).isEqualTo("토큰 재발급 엔드포인트 만들어줘");
			assertThat(prompt.title()).isEqualTo("토큰 재발급 API 추가");
		}

		// 다른 팀: 이 팀 검색은 403이고, 그 팀 검색에는 이 팀 기록이 섞이지 않는다.
		Fixture other = fixture("남의팀");
		for (String key : List.of(other.team().teamKey(), other.yejunKey())) {
			assertThat(status(HttpMethod.GET, "/api/teams/" + f.team().id() + "/search?q=" + "재발급", key))
				.isIn(403, 404);
		}
		SearchView theirs = search(other.team(), other.team().teamKey(), Map.of("q", "재발급", "limit", "50"));
		Set<UUID> ours = new HashSet<>();
		search(f.team(), f.team().teamKey(), Map.of("q", "재발급", "limit", "50")).items().forEach(h -> ours.add(h.id()));
		assertThat(theirs.items()).isNotEmpty().noneMatch(h -> ours.contains(h.id()));
		assertThat(search(other.team(), other.team().teamKey(), Map.of("q", "비밀번호")).items()).isEmpty();
		// 연동 키(GitHub Action)는 검색할 수 없다.
		String integration = call(HttpMethod.POST, "/api/teams/" + f.team().id() + "/integration-key", f.team().teamKey(),
				null, TeamInfo.IntegrationKey.class)
			.key();
		assertThat(status(HttpMethod.GET, "/api/teams/" + f.team().id() + "/search?q=x", integration)).isEqualTo(403);
	}

	@Test
	void pagesNewestFirstWithCursorAndRejectsBadInput() {
		TeamInfo.Created team = createTeam("쪽팀");
		MemberInfo m = addMember(team, "민지");
		String key = issueKey(team, m);
		CardView card = call(HttpMethod.POST, "/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", "쪽 나누기"), CardView.class);
		for (int i = 1; i <= 5; i++) {
			call(HttpMethod.POST, "/api/cards/" + card.id() + "/comments", key, Map.of("body", "회의록 " + i), Map.class);
		}
		List<String> seen = new java.util.ArrayList<>();
		String cursor = null;
		int pages = 0;
		do {
			Map<String, String> params = new HashMap<>(Map.of("q", "회의록", "limit", "2"));
			if (cursor != null) {
				params.put("cursor", cursor);
			}
			SearchView page = search(team, key, params);
			page.items().forEach(h -> seen.add(h.snippet()));
			cursor = page.nextCursor();
			pages++;
		}
		while (cursor != null && pages < 10);
		assertThat(pages).isEqualTo(3);
		assertThat(seen).containsExactly("회의록 5", "회의록 4", "회의록 3", "회의록 2", "회의록 1");

		assertThat(status(HttpMethod.GET, "/api/teams/" + team.id() + "/search?cursor=nope", key)).isEqualTo(400);
		assertThat(status(HttpMethod.GET, "/api/teams/" + team.id() + "/search?kind=email", key)).isEqualTo(400);
		assertThat(status(HttpMethod.GET, "/api/teams/" + team.id() + "/search?from=2026-13-01", key)).isEqualTo(400);
		assertThat(status(HttpMethod.GET, "/api/teams/" + team.id() + "/search?from=2026-12-02&to=2026-12-01", key))
			.isEqualTo(400);
	}

	@Test
	void queryCountStaysConstantAsResultsGrow() {
		Fixture f = fixture("쿼리팀");
		Map<String, String> params = Map.of("q", "재발급", "limit", "50");
		long small = countSql(() -> search(f.team(), f.team().teamKey(), params));
		int before = search(f.team(), f.team().teamKey(), params).items().size();
		for (int i = 0; i < 4; i++) {
			String sid = "more-" + UUID.randomUUID();
			event(f.yejunKey(), "SessionStart", sid, null, null, f.card().id());
			event(f.yejunKey(), "Stop", sid, null, List.of("src/auth/Extra" + i + ".java"), null);
			call(HttpMethod.POST, "/v1/sessions/" + sid + "/summary", f.yejunKey(), Map.of("summary", "재발급 보완 " + i),
					Map.class);
			call(HttpMethod.POST, "/api/cards/" + f.card().id() + "/comments", f.seojunKey(),
					Map.of("body", "재발급 질문 " + i), Map.class);
		}
		long large = countSql(() -> search(f.team(), f.team().teamKey(), params));
		assertThat(search(f.team(), f.team().teamKey(), params).items().size()).isGreaterThan(before);
		assertThat(small).isPositive();
		assertThat(large).isEqualTo(small);
	}

	private static SearchView.Hit hit(SearchView view, String kind) {
		return view.items().stream().filter(h -> h.kind().equals(kind)).findFirst().orElseThrow();
	}

	private static List<String> kinds(SearchView view) {
		return view.items().stream().map(SearchView.Hit::kind).distinct().toList();
	}

	private static List<String> highlighted(SearchView.Hit hit) {
		return hit.highlights().stream().map(r -> hit.snippet().substring(r.start(), r.end())).toList();
	}

	private long countSql(Runnable action) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.clear();
		action.run();
		return statistics.getPrepareStatementCount();
	}

	private SearchView search(TeamInfo.Created team, String key, Map<String, String> params) {
		UriComponentsBuilder uri = UriComponentsBuilder.fromUriString("http://localhost:" + port + "/api/teams/{id}/search");
		params.forEach(uri::queryParam);
		return http.get()
			.uri(uri.encode().buildAndExpand(team.id()).toUri())
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve()
			.body(SearchView.class);
	}

	private void event(String key, String type, String sessionId, String prompt, List<String> files, UUID cardId) {
		call(HttpMethod.POST, "/v1/events", key, new IncomingEvent("e-" + UUID.randomUUID(), type, "claude-code",
				sessionId, Instant.now(), null, null, null, null, null, null, prompt, files,
				cardId == null ? null : cardId.toString()), Map.class);
	}

	private void commit(String key, String hash, String message, List<String> files) {
		call(HttpMethod.POST, "/v1/events", key, Map.of("eventId", "h-" + UUID.randomUUID(), "event", "HumanWork",
				"agent", "git", "sessionId", "git-human-work", "occurredAt", Instant.now().toString(), "changedFiles",
				files, "commit", Map.of("hash", hash, "message", message, "branch", "main", "files", files)), Map.class);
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

	private int status(HttpMethod method, String path, String key) {
		return http.method(method)
			.uri(path)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.exchange((req, res) -> res.getStatusCode().value());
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
