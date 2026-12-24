package dev.teamai;

import java.time.Instant;
import java.util.List;
import java.util.Map;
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

import dev.teamai.board.CardView;
import dev.teamai.home.HomeView;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 홈(오늘) 화면 묶음 API: 팀 키·개인 키 읽기, 다른 팀 막기, 나간 팀원 빼기, 겹침 한 줄 묶기와 '알고 진행', 나에게 온 것 처리 뒤 빠짐,
 * 다음 세션 문맥이 실제 세션 시작 문맥({@code GET /api/cards/{id}})과 같음.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class HomeIntegrationTest {

	@LocalServerPort
	int port;

	@Autowired
	EntityManagerFactory entityManagerFactory;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void teamKeyAndMemberKeyReadHomeAndOtherTeamsAreRejected() {
		TeamInfo.Created team = createTeam("홈팀");
		MemberInfo yejun = addMember(team, "김예준");
		String yejunKey = issueKey(team, yejun);
		MemberInfo gone = addMember(team, "나간이");
		String goneKey = issueKey(team, gone);
		humanWork(goneKey, "git-human", List.of("README.md"));
		call(HttpMethod.DELETE, "/api/teams/" + team.id() + "/members/" + gone.id(), team.teamKey(), null, Void.class);

		HomeView asTeam = home(team, team.teamKey());
		assertThat(asTeam.viewer().kind()).isEqualTo("TEAM");
		assertThat(asTeam.myCards()).isEmpty();
		assertThat(asTeam.memberCount()).isEqualTo(1);
		assertThat(asTeam.people()).extracting(HomeView.Person::name).containsExactly("김예준");

		HomeView asMember = home(team, yejunKey);
		assertThat(asMember.viewer().kind()).isEqualTo("MEMBER");
		assertThat(asMember.viewer().memberName()).isEqualTo("김예준");
		assertThat(asMember.people()).extracting(HomeView.Person::name).containsExactly("김예준");
		assertThat(asMember.people().getFirst().working()).isFalse();

		TeamInfo.Created other = createTeam("남의팀");
		String otherMemberKey = issueKey(other, addMember(other, "외부인"));
		for (String key : List.of(other.teamKey(), otherMemberKey)) {
			assertThat(status(HttpMethod.GET, "/api/teams/" + team.id() + "/home", key, null)).isIn(403, 404);
			assertThat(status(HttpMethod.POST, "/api/teams/" + team.id() + "/home/done", key,
					Map.of("key", "mention:" + UUID.randomUUID())))
				.isIn(403, 404);
			assertThat(status(HttpMethod.POST, "/api/teams/" + team.id() + "/home/overlaps/continue", key,
					Map.of("path", "README.md")))
				.isIn(403, 404);
		}
		// 처리 표시와 알고 진행은 개인 키만 쓴다.
		assertThat(status(HttpMethod.POST, "/api/teams/" + team.id() + "/home/done", team.teamKey(),
				Map.of("key", "mention:" + UUID.randomUUID())))
			.isEqualTo(403);
		assertThat(status(HttpMethod.POST, "/api/teams/" + team.id() + "/home/done", yejunKey,
				Map.of("key", "anything")))
			.isEqualTo(400);
	}

	@Test
	void overlapsAreGroupedIntoOneLinePerFileAndContinueHidesItAndRecordsCardActivity() {
		TeamInfo.Created team = createTeam("겹침홈팀");
		MemberInfo yejun = addMember(team, "김예준");
		MemberInfo harin = addMember(team, "최하린");
		String yejunKey = issueKey(team, yejun);
		String harinKey = issueKey(team, harin);

		CardView login = createCard(team, "쿠키 로그인", yejun.id(), List.of());
		move(team, login.id(), "IN_PROGRESS");
		String s = "s-" + UUID.randomUUID();
		event(yejunKey, "SessionStart", s, null, login.id());
		event(yejunKey, "Stop", s, List.of("config/SecurityConfig.java"), null);
		// 최하린은 IntelliJ에서 같은 파일을 편집 중이다.
		humanWork(harinKey, "ide-editing", List.of("config/SecurityConfig.java"));

		HomeView forYejun = home(team, yejunKey);
		assertThat(forYejun.workingCount()).isEqualTo(2);
		assertThat(forYejun.overlaps()).singleElement().satisfies(line -> {
			assertThat(line.path()).isEqualTo("config/SecurityConfig.java");
			assertThat(line.mine()).isTrue();
			assertThat(line.workers()).extracting(w -> w.memberName()).containsExactlyInAnyOrder("김예준", "최하린");
		});
		HomeView.Person harinNow = forYejun.people()
			.stream()
			.filter(p -> p.name().equals("최하린"))
			.findFirst()
			.orElseThrow();
		assertThat(harinNow.kind()).isEqualTo("HUMAN_WORK");
		assertThat(harinNow.source()).isEqualTo("ide");
		assertThat(harinNow.overlap()).isTrue();
		HomeView.Person yejunNow = forYejun.people()
			.stream()
			.filter(p -> p.name().equals("김예준"))
			.findFirst()
			.orElseThrow();
		assertThat(yejunNow.agent()).isEqualTo("claude-code");
		assertThat(yejunNow.card().number()).isEqualTo(login.number());
		assertThat(yejunNow.file()).isEqualTo("config/SecurityConfig.java");
		assertThat(forYejun.myCards()).singleElement().satisfies(c -> {
			assertThat(c.overlap()).isTrue();
			assertThat(c.next().overlaps()).singleElement().satisfies(n -> {
				assertThat(n.withMemberName()).isEqualTo("최하린");
				assertThat(n.path()).isEqualTo("config/SecurityConfig.java");
			});
		});

		Map<?, ?> recorded = call(HttpMethod.POST, "/api/teams/" + team.id() + "/home/overlaps/continue", yejunKey,
				Map.of("path", "config/SecurityConfig.java"), Map.class);
		assertThat(recorded.get("recorded")).isEqualTo(1);
		assertThat(home(team, yejunKey).overlaps()).isEmpty();
		// 다른 팀원 화면에는 그대로 남는다.
		assertThat(home(team, harinKey).overlaps()).hasSize(1);
		CardView after = call(HttpMethod.GET, "/api/cards/" + login.id(), team.teamKey(), null, CardView.class);
		assertThat(after.activities()).anySatisfy(a -> {
			assertThat(a.kind()).isEqualTo("OVERLAP_CONTINUED");
			assertThat(a.filePath()).isEqualTo("config/SecurityConfig.java");
			assertThat(a.memberName()).isEqualTo("김예준");
		});
		// 내 작업과 겹치지 않은 파일은 알고 진행할 수 없다.
		assertThat(status(HttpMethod.POST, "/api/teams/" + team.id() + "/home/overlaps/continue", yejunKey,
				Map.of("path", "docs/none.md")))
			.isEqualTo(404);
	}

	@Test
	void inboxItemsLeaveWhenHandledAndNextSessionContextMatchesCardContext() {
		TeamInfo.Created team = createTeam("받은팀");
		MemberInfo doyun = addMember(team, "이도윤");
		MemberInfo seojun = addMember(team, "서준");
		String doyunKey = issueKey(team, doyun);
		String seojunKey = issueKey(team, seojun);

		// 이도윤이 일하던 카드를 서준에게 넘긴다.
		CardView card = createCard(team, "목록 N+1 고치기", doyun.id(), List.of());
		move(team, card.id(), "IN_PROGRESS");
		String s = "s-" + UUID.randomUUID();
		event(doyunKey, "SessionStart", s, null, card.id());
		event(doyunKey, "SessionEnd", s, null, null);
		call(HttpMethod.PATCH, "/api/cards/" + card.id() + "/assignee", team.teamKey(),
				Map.of("assigneeId", seojun.id()), CardView.class);
		// 이도윤이 카드 대화에서 서준을 부르고, PR 리뷰 수정 요청이 들어온다.
		call(HttpMethod.POST, "/api/cards/" + card.id() + "/comments", doyunKey,
				Map.of("body", "@서준 fetch join 부분 봐 주세요"), Map.class);
		String integrationKey = call(HttpMethod.POST, "/api/teams/" + team.id() + "/integration-key", team.teamKey(),
				null, TeamInfo.IntegrationKey.class)
			.key();
		call(HttpMethod.POST, "/v1/reviews", integrationKey,
				Map.of("prNumber", 14, "branch", "card-" + card.number() + "-n1", "reviewId", 990001L, "author",
						"coderabbit[bot]", "state", "changes_requested", "body", "페이지 크기 테스트가 필요해요"),
				Map.class);

		HomeView home = home(team, seojunKey);
		assertThat(home.inbox()).extracting(HomeView.InboxItem::kind)
			.containsExactlyInAnyOrder(HomeView.MENTION, HomeView.HANDOFF);
		HomeView.InboxItem mention = item(home, HomeView.MENTION);
		assertThat(mention.fromName()).isEqualTo("이도윤");
		assertThat(mention.card().number()).isEqualTo(card.number());
		assertThat(mention.text()).contains("fetch join");
		HomeView.InboxItem handoff = item(home, HomeView.HANDOFF);
		assertThat(handoff.fromName()).isEqualTo("이도윤");
		assertThat(handoff.card().id()).isEqualTo(card.id());
		// 부른 사람(이도윤)의 나에게 온 것에는 없다.
		assertThat(home(team, doyunKey).inbox()).isEmpty();

		// 다음 세션 문맥은 훅이 세션 시작 때 읽는 카드 문맥과 같다.
		CardView context = call(HttpMethod.GET, "/api/cards/" + card.id(), seojunKey, null, CardView.class);
		assertThat(home.myCards()).singleElement().satisfies(c -> {
			assertThat(c.next().comments()).isEqualTo(context.recentComments()).hasSize(1);
			assertThat(c.next().reviewTodos()).isEqualTo(context.reviewTodos()).hasSize(1);
			assertThat(c.next().handoff()).isEqualTo(context.handoff());
			assertThat(c.next().handoff()).isNotNull();
		});

		// 답 댓글을 쓰면 @부름이, 받기를 누르면 인수인계가 빠진다.
		call(HttpMethod.POST, "/api/cards/" + card.id() + "/comments", seojunKey, Map.of("body", "네 볼게요"),
				Map.class);
		assertThat(home(team, seojunKey).inbox()).extracting(HomeView.InboxItem::kind)
			.containsExactly(HomeView.HANDOFF);
		assertThat(status(HttpMethod.POST, "/api/teams/" + team.id() + "/home/done", seojunKey,
				Map.of("key", handoff.key())))
			.isEqualTo(204);
		assertThat(home(team, seojunKey).inbox()).isEmpty();
	}

	/**
	 * 홈 묶음 API의 쿼리 수는 팀원·진행 카드·세션·겹침·@부름 수와 상관없이 일정하다(ui/02에서 기록 검색 작업과 묶어 미룬 시험). 나간 팀원
	 * 거르기(ui/02)와 팀원 칸의 키트 갱신 표시(ops/01)가 붙은 뒤에도 팀원마다 쿼리가 늘지 않는다. '내 카드'는 카드마다 세션 시작 문맥과 같은
	 * 다음 세션 문맥을 읽어 카드 수만큼 늘어나므로(알려진 비용) 여기서는 늘리지 않는다.
	 */
	@Test
	void homeQueryCountStaysFlatAsTheTeamGrows() {
		TeamInfo.Created team = createTeam("쿼리홈팀");
		MemberInfo yejun = addMember(team, "김예준");
		String yejunKey = issueKey(team, yejun);
		// 처음부터 두 명이 같은 범위를 건드려 겹침·부름 경로가 모두 돌게 한다(빈 목록이면 건너뛰는 조회가 있어서).
		grow(team, yejun, 2);
		home(team, yejunKey);
		long small = countSql(() -> home(team, yejunKey));

		grow(team, yejun, 4);
		HomeView larger = home(team, yejunKey);
		long large = countSql(() -> home(team, yejunKey));

		assertThat(larger.people()).hasSize(7);
		assertThat(larger.inbox()).hasSizeGreaterThanOrEqualTo(6);
		assertThat(small).isPositive();
		assertThat(large).isEqualTo(small);
	}

	@Test
	void peopleStripFallsBackToAssignedInProgressOrInReviewCardForHumanWorkAndIdleMembers() {
		TeamInfo.Created team = createTeam("카드표시홈팀");
		MemberInfo humanMember = addMember(team, "상엽");
		MemberInfo reviewOnly = addMember(team, "양현");
		MemberInfo bothStates = addMember(team, "승현");
		MemberInfo todoAndDone = addMember(team, "수영");
		String humanKey = issueKey(team, humanMember);

		// 직접 작업(git) 팀원: 리뷰 중 카드가 있으면 지금 작업 중 스트립에 해당 카드가 표시된다.
		CardView dmCard = createCard(team, "DM 대화방 구현", humanMember.id(), List.of());
		move(team, dmCard.id(), "IN_REVIEW");
		humanWork(humanKey, "git-human", List.of("src/dm/Conversation.java"));

		// 세션이 없는(쉬는 중) 팀원: 리뷰 중 카드가 있으면 그 카드가 표시되고 working은 false 유지.
		CardView contentCard = createCard(team, "콘텐츠 모델 구현", reviewOnly.id(), List.of());
		move(team, contentCard.id(), "IN_REVIEW");

		// 진행 중과 리뷰 중 카드가 모두 있으면 진행 중 카드를 우선 표시한다.
		CardView reviewCard = createCard(team, "리뷰 중 카드", bothStates.id(), List.of());
		move(team, reviewCard.id(), "IN_REVIEW");
		CardView progressCard = createCard(team, "진행 중 카드", bothStates.id(), List.of());
		move(team, progressCard.id(), "IN_PROGRESS");

		// 할 일·완료 카드만 있는 팀원은 연결된 카드 없음(null) 유지.
		createCard(team, "아직 할 일", todoAndDone.id(), List.of());
		CardView doneCard = createCard(team, "끝난 카드", todoAndDone.id(), List.of());
		move(team, doneCard.id(), "DONE");

		HomeView view = home(team, team.teamKey());
		HomeView.Person pHuman = view.people().stream().filter(p -> p.name().equals("상엽")).findFirst().orElseThrow();
		assertThat(pHuman.working()).isTrue();
		assertThat(pHuman.kind()).isEqualTo("HUMAN_WORK");
		assertThat(pHuman.card()).isNotNull();
		assertThat(pHuman.card().number()).isEqualTo(dmCard.number());

		HomeView.Person pReview = view.people().stream().filter(p -> p.name().equals("양현")).findFirst().orElseThrow();
		assertThat(pReview.working()).isFalse();
		assertThat(pReview.card()).isNotNull();
		assertThat(pReview.card().number()).isEqualTo(contentCard.number());

		HomeView.Person pBoth = view.people().stream().filter(p -> p.name().equals("승현")).findFirst().orElseThrow();
		assertThat(pBoth.card()).isNotNull();
		assertThat(pBoth.card().number()).isEqualTo(progressCard.number());

		HomeView.Person pIdle = view.people().stream().filter(p -> p.name().equals("수영")).findFirst().orElseThrow();
		assertThat(pIdle.card()).isNull();
	}

	/** 팀원 n명을 더한다: 각자 진행 중 카드·세션·바꾼 파일(같은 범위), 김예준을 부르는 댓글. */
	private void grow(TeamInfo.Created team, MemberInfo me, int n) {
		for (int i = 0; i < n; i++) {
			MemberInfo m = addMember(team, "팀원" + UUID.randomUUID().toString().substring(0, 6));
			String key = issueKey(team, m);
			CardView card = createCard(team, "진행 카드 " + m.name(), m.id(), List.of("src/shared/**"));
			move(team, card.id(), "IN_PROGRESS");
			String s = "s-" + UUID.randomUUID();
			event(key, "SessionStart", s, null, card.id());
			event(key, "Stop", s, List.of("src/shared/File" + i + ".java"), null);
			call(HttpMethod.POST, "/api/cards/" + card.id() + "/comments", key,
					Map.of("body", "@" + me.name() + " 확인 부탁해요"), Map.class);
		}
	}

	private long countSql(Runnable action) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.clear();
		action.run();
		return statistics.getPrepareStatementCount();
	}

	private static HomeView.InboxItem item(HomeView home, String kind) {
		return home.inbox().stream().filter(i -> i.kind().equals(kind)).findFirst().orElseThrow();
	}

	private HomeView home(TeamInfo.Created team, String key) {
		return call(HttpMethod.GET, "/api/teams/" + team.id() + "/home", key, null, HomeView.class);
	}

	private void humanWork(String key, String sessionId, List<String> files) {
		call(HttpMethod.POST, "/v1/events", key, new IncomingEvent("h-" + UUID.randomUUID(), "HumanWork", "git",
				sessionId, Instant.now(), null, null, null, null, null, null, null, files), Map.class);
	}

	private void event(String key, String type, String sessionId, List<String> changedFiles, UUID cardId) {
		call(HttpMethod.POST, "/v1/events", key, new IncomingEvent("e-" + UUID.randomUUID(), type, "claude-code",
				sessionId, Instant.now(), null, null, null, null, null, null, null, changedFiles,
				cardId == null ? null : cardId.toString()), Map.class);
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

	private CardView createCard(TeamInfo.Created team, String title, UUID assigneeId, List<String> scope) {
		return call(HttpMethod.POST, "/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", title, "assigneeId", assigneeId, "fileScope", scope), CardView.class);
	}

	private void move(TeamInfo.Created team, UUID cardId, String status) {
		call(HttpMethod.PATCH, "/api/cards/" + cardId + "/status", team.teamKey(), Map.of("status", status),
				CardView.class);
	}

	private int status(HttpMethod method, String path, String key, Object body) {
		var spec = http.method(method).uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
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
