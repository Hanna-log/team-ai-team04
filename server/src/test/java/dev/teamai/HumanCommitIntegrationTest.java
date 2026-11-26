package dev.teamai;

import java.time.Instant;
import java.time.LocalDate;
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
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import dev.teamai.board.CardView;
import dev.teamai.digest.DigestComposer;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.session.SessionService;
import dev.teamai.session.SessionViews;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/** 직접 작업 커밋이 팀 기록·카드·매일 요약·인수인계에 AI 세션과 나란히 들어가는지. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class HumanCommitIntegrationTest {

	@LocalServerPort
	int port;

	@Autowired
	SessionService sessionService;

	@Autowired
	EntityManagerFactory entityManagerFactory;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void commitBecomesHumanWorkRowInTeamLogInTimeOrderAndOtherTeamIsExcluded() {
		TeamInfo.Created team = createTeam("기록팀");
		MemberInfo jimin = addMember(team, "지민");
		MemberInfo seojun = addMember(team, "서준");
		String jiminKey = issueKey(team, jimin);
		String s = "ai-" + UUID.randomUUID();
		event(jiminKey, "SessionStart", s, Instant.now().minusSeconds(120), null, null);
		event(jiminKey, "SessionEnd", s, Instant.now().minusSeconds(100), List.of("web/App.tsx"), null);
		commit(issueKey(team, seojun), Instant.now().minusSeconds(60), "a1b2c3d", "로그인 버튼 고침 token=supersecretvalue1",
				"feature/x", List.of("web/Login.tsx", "web/Button.tsx"));
		TeamInfo.Created other = createTeam("남의팀");
		commit(issueKey(other, addMember(other, "외부인")), Instant.now(), "ffff111", "남의 커밋", "main",
				List.of("a.txt"));

		List<SessionViews.Item> log = sessions(team);
		assertThat(log).hasSize(2);
		SessionViews.Item human = log.getFirst();
		assertThat(human.agent()).isEqualTo("human");
		assertThat(human.memberName()).isEqualTo("서준");
		assertThat(human.closed()).isTrue();
		assertThat(human.commit().hash()).isEqualTo("a1b2c3d");
		assertThat(human.commit().branch()).isEqualTo("feature/x");
		assertThat(human.commit().message()).startsWith("로그인 버튼 고침").doesNotContain("supersecretvalue1");
		assertThat(human.changedFiles()).containsExactlyInAnyOrder("web/Login.tsx", "web/Button.tsx");
		assertThat(human.cardId()).isNull();
		assertThat(log.get(1).commit()).isNull();
	}

	@Test
	void commitLinksCardByBranchNumberThenByFileScopeElseNone() {
		TeamInfo.Created team = createTeam("카드팀");
		MemberInfo seojun = addMember(team, "서준");
		MemberInfo jimin = addMember(team, "지민");
		String key = issueKey(team, seojun);
		CardView byNumber = createCard(team, "번호 카드", jimin.id(), List.of("docs/**"));
		CardView byScope = createCard(team, "범위 카드", seojun.id(), List.of("auth/**"));
		move(byScope.id(), team.teamKey(), "IN_PROGRESS");

		commit(key, Instant.now().minusSeconds(30), "aaaa001", "번호", "card-" + byNumber.number() + "-login",
				List.of("auth/Login.java"));
		commit(key, Instant.now().minusSeconds(20), "aaaa002", "범위", "main", List.of("auth/Token.java"));
		commit(key, Instant.now().minusSeconds(10), "aaaa003", "없음", "main", List.of("web/Other.tsx"));

		Map<String, UUID> cardByHash = new java.util.HashMap<>();
		sessions(team).forEach(i -> cardByHash.put(i.commit().hash(), i.cardId()));
		assertThat(cardByHash.get("aaaa001")).isEqualTo(byNumber.id());
		assertThat(cardByHash.get("aaaa002")).isEqualTo(byScope.id());
		assertThat(cardByHash.get("aaaa003")).isNull();

		CardView card = get(byScope.id(), team.teamKey());
		assertThat(card.sessions()).singleElement().satisfies(a -> {
			assertThat(a.commit().message()).isEqualTo("범위");
			assertThat(a.active()).isFalse();
		});
		assertThat(card.assignee().session()).isNull();
	}

	@Test
	void commitDuringAiSessionOnSameFilesAndResentCommitAreNotRecordedTwice() {
		TeamInfo.Created team = createTeam("중복팀");
		MemberInfo jimin = addMember(team, "지민");
		String key = issueKey(team, jimin);
		String s = "ai-" + UUID.randomUUID();
		event(key, "SessionStart", s, Instant.now().minusSeconds(60), null, null);
		event(key, "Stop", s, Instant.now().minusSeconds(30), List.of("auth/Login.java"), null);
		commit(key, Instant.now(), "bbbb001", "AI 세션 중 커밋", "main", List.of("auth/Login.java"));
		commit(key, Instant.now(), "bbbb002", "직접", "main", List.of("docs/A.md"));
		commit(key, Instant.now(), "bbbb002", "직접", "main", List.of("docs/A.md"));

		List<SessionViews.Item> log = sessions(team);
		assertThat(log).filteredOn(i -> i.commit() != null)
			.singleElement()
			.satisfies(i -> assertThat(i.commit().hash()).isEqualTo("bbbb002"));
	}

	@Test
	void oldHookEventWithoutCommitIsAcceptedAndMakesNoTeamLogRow() {
		TeamInfo.Created team = createTeam("옛훅팀");
		String key = issueKey(team, addMember(team, "지민"));
		Map<?, ?> result = post("/v1/events", key, new IncomingEvent("h-" + UUID.randomUUID(), "HumanWork", "git",
				"git-human-work", Instant.now(), null, null, null, null, null, null, null, List.of("a.txt")), Map.class);
		assertThat(result.get("accepted")).isEqualTo(1);
		assertThat(sessions(team)).isEmpty();
	}

	@Test
	void digestAndHandoffIncludePreviousAssigneesHumanWork() {
		TeamInfo.Created team = createTeam("요약팀");
		MemberInfo seojun = addMember(team, "서준");
		MemberInfo jimin = addMember(team, "지민");
		String key = issueKey(team, seojun);
		CardView card = createCard(team, "로그인", seojun.id(), List.of("auth/**"));
		move(card.id(), team.teamKey(), "IN_PROGRESS");
		commit(key, Instant.now().minusSeconds(20), "cccc001", "토큰 검사 추가", "main", List.of("auth/Token.java"));
		commit(key, Instant.now().minusSeconds(10), "cccc002", "로그인 화면 정리", "main",
				List.of("auth/Login.java", "auth/Token.java"));

		List<String> digest = DigestComposer.compose("요약팀", LocalDate.now(),
				sessionService.activeSince(team.id(), Instant.now().minusSeconds(3600)), List.of(), List.of());
		assertThat(String.join("\n", digest)).contains("__서준__")
			.contains("직접 작업: 커밋 2개, 파일 2개 — 로그인 화면 정리 / 토큰 검사 추가");

		reassign(card.id(), team.teamKey(), jimin.id());
		CardView.Handoff handoff = get(card.id(), team.teamKey()).handoff();
		assertThat(handoff).isNotNull();
		assertThat(handoff.sessions()).hasSize(2).allSatisfy(h -> assertThat(h.commit()).isNotNull());
		assertThat(handoff.sessions().getFirst().commit().message()).isEqualTo("로그인 화면 정리");
		assertThat(handoff.changedFiles()).contains("auth/Login.java", "auth/Token.java");
	}

	@Test
	void teamLogQueryCountStaysConstantWithMoreCommits() {
		TeamInfo.Created team = createTeam("쿼리팀");
		String key = issueKey(team, addMember(team, "지민"));
		commit(key, Instant.now(), "dddd001", "하나", "main", List.of("a.txt"));
		long one = countSql(() -> sessions(team));
		for (int i = 2; i <= 6; i++) {
			commit(key, Instant.now(), "dddd00" + i, "여럿", "main", List.of("a" + i + ".txt", "b" + i + ".txt"));
		}
		long many = countSql(() -> sessions(team));
		assertThat(many).isEqualTo(one);
	}

	private long countSql(Runnable action) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.clear();
		action.run();
		return statistics.getPrepareStatementCount();
	}

	private void commit(String key, Instant at, String hash, String message, String branch, List<String> files) {
		post("/v1/events", key, Map.of("eventId", "h-" + UUID.randomUUID(), "event", "HumanWork", "agent", "git",
				"sessionId", "git-human-work", "occurredAt", at.toString(), "changedFiles", files, "commit",
				Map.of("hash", hash, "message", message, "branch", branch, "files", files)), Map.class);
	}

	private void event(String key, String type, String sessionId, Instant at, List<String> changedFiles, UUID cardId) {
		post("/v1/events", key, new IncomingEvent("e-" + UUID.randomUUID(), type, "claude-code", sessionId, at, null,
				null, null, null, null, null, null, changedFiles, cardId == null ? null : cardId.toString()), Map.class);
	}

	private List<SessionViews.Item> sessions(TeamInfo.Created team) {
		return http.get()
			.uri("/api/teams/{id}/sessions", team.id())
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.retrieve()
			.body(new ParameterizedTypeReference<>() {
			});
	}

	private CardView get(UUID cardId, String key) {
		return http.get()
			.uri("/api/cards/{id}", cardId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve()
			.body(CardView.class);
	}

	private TeamInfo.Created createTeam(String name) {
		return post("/api/teams", null, Map.of("name", name + "-" + UUID.randomUUID()), TeamInfo.Created.class);
	}

	private MemberInfo addMember(TeamInfo.Created team, String name) {
		return post("/api/teams/" + team.id() + "/members", team.teamKey(), Map.of("name", name, "agent", "claude-code"),
				MemberInfo.class);
	}

	private String issueKey(TeamInfo.Created team, MemberInfo member) {
		return post("/api/teams/" + team.id() + "/members/" + member.id() + "/keys", team.teamKey(), null,
				TeamInfo.IssuedKey.class)
			.key();
	}

	private CardView createCard(TeamInfo.Created team, String title, UUID assigneeId, List<String> scope) {
		return post("/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", title, "assigneeId", assigneeId, "fileScope", scope), CardView.class);
	}

	private void move(UUID cardId, String key, String status) {
		patch("/api/cards/" + cardId + "/status", key, Map.of("status", status));
	}

	private void reassign(UUID cardId, String key, UUID assigneeId) {
		patch("/api/cards/" + cardId + "/assignee", key, Map.of("assigneeId", assigneeId));
	}

	private void patch(String path, String key, Object body) {
		http.patch()
			.uri(path)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.retrieve()
			.toBodilessEntity();
	}

	private <T> T post(String path, String key, Object body, Class<T> type) {
		var spec = http.post().uri(path).contentType(MediaType.APPLICATION_JSON);
		if (key != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		}
		if (body != null) {
			spec = spec.body(body);
		}
		return spec.retrieve().body(type);
	}

}
