package dev.teamai;

import java.time.Duration;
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
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import dev.teamai.board.CardView;
import dev.teamai.board.WorkingNowView;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 팀의 '지금 작업 중' 목록: AI 세션 파일·직접 작업 파일·카드 예정 범위 구분, 오래된 것 제외, 팀 경계, 겹침 표시. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WorkingNowIntegrationTest {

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
	void listsAiSessionHumanWorkAndPlannedScopeSeparatelyWithOverlapAndLookup() {
		TeamInfo.Created team = createTeam("지금팀");
		MemberInfo yejun = addMember(team, "김예준", "claude-code");
		MemberInfo seojun = addMember(team, "서준", "codex");
		MemberInfo minji = addMember(team, "민지", "claude-code");
		MemberInfo old = addMember(team, "오래된", "claude-code");
		String yejunKey = issueKey(team, yejun);
		String seojunKey = issueKey(team, seojun);
		String oldKey = issueKey(team, old);

		CardView login = createCard(team, "로그인 API 만들기", yejun.id(), List.of("src/auth/**"));
		move(login.id(), team.teamKey(), "IN_PROGRESS");
		String s = "s-" + UUID.randomUUID();
		event(yejunKey, "SessionStart", s, "claude-code", null, login.id());
		event(yejunKey, "Stop", s, "claude-code", List.of("src/auth/LoginService.java"), null);

		// 직접 작업: 서준이 범위 안의 다른 파일을 고친다(겹침), 오래된 직접 작업은 뺀다.
		humanWork(seojunKey, Instant.now(), List.of("src/auth/Token.java", "README.md"));
		humanWork(oldKey, Instant.now().minus(Duration.ofHours(25)), List.of("src/auth/LoginService.java"));
		// 끝난 세션은 뺀다.
		String ended = "e-" + UUID.randomUUID();
		event(oldKey, "SessionStart", ended, "claude-code", null, null);
		event(oldKey, "Stop", ended, "claude-code", List.of("src/auth/LoginService.java"), null);
		event(oldKey, "SessionEnd", ended, "claude-code", null, null);
		// 카드 범위만 있는 팀원.
		CardView docs = createCard(team, "문서 정리", minji.id(), List.of("docs/"));
		move(docs.id(), team.teamKey(), "IN_PROGRESS");

		// 다른 팀 데이터는 보이지 않는다.
		TeamInfo.Created other = createTeam("남의팀");
		humanWork(issueKey(other, addMember(other, "외부인", "claude-code")), Instant.now(),
				List.of("src/auth/LoginService.java"));

		WorkingNowView view = workingNow(team, team.teamKey(), "src/auth/LoginService.java");

		assertThat(view.entries()).extracting(WorkingNowView.Entry::memberName)
			.containsExactlyInAnyOrder("김예준", "서준", "민지");
		WorkingNowView.Entry ai = entry(view, "김예준");
		assertThat(ai.kind()).isEqualTo(WorkingNowView.AI_SESSION);
		assertThat(ai.agent()).isEqualTo("claude-code");
		assertThat(ai.card().number()).isEqualTo(login.number());
		assertThat(ai.card().title()).isEqualTo("로그인 API 만들기");
		assertThat(ai.files()).containsExactly(new WorkingNowView.FileItem("src/auth/LoginService.java", false, false),
				new WorkingNowView.FileItem("src/auth/**", true, true));

		WorkingNowView.Entry human = entry(view, "서준");
		assertThat(human.kind()).isEqualTo(WorkingNowView.HUMAN_WORK);
		assertThat(human.agent()).isNull();
		assertThat(human.card()).isNull();
		assertThat(human.files()).containsExactly(new WorkingNowView.FileItem("README.md", false, false),
				new WorkingNowView.FileItem("src/auth/Token.java", false, true));

		WorkingNowView.Entry planned = entry(view, "민지");
		assertThat(planned.kind()).isEqualTo(WorkingNowView.CARD_SCOPE);
		assertThat(planned.files()).containsExactly(new WorkingNowView.FileItem("docs/", true, false));

		assertThat(view.files()).filteredOn(WorkingNowView.FileRow::overlap)
			.extracting(WorkingNowView.FileRow::path)
			.containsExactlyInAnyOrder("src/auth/**", "src/auth/Token.java");

		assertThat(view.lookup().workers()).singleElement().satisfies(w -> {
			assertThat(w.memberName()).isEqualTo("김예준");
			assertThat(w.planned()).isFalse();
		});
		WorkingNowView scopeOnly = workingNow(team, yejunKey, "docs/guide.md");
		assertThat(scopeOnly.lookup().workers()).singleElement().satisfies(w -> {
			assertThat(w.memberName()).isEqualTo("민지");
			assertThat(w.planned()).isTrue();
		});
		assertThat(workingNow(team, yejunKey, "web/App.tsx").lookup().workers()).isEmpty();

		assertThatThrownBy(() -> workingNow(team, other.teamKey(), null))
			.isInstanceOf(HttpClientErrorException.class);
	}

	@Test
	void ideEditingJoinsWorkingNowAndOverlapButExpiresAndMakesNoRecordRow() {
		TeamInfo.Created team = createTeam("편집팀");
		MemberInfo editor = addMember(team, "편집자", "claude-code");
		MemberInfo gone = addMember(team, "떠난이", "claude-code");
		MemberInfo ai = addMember(team, "에이아이", "claude-code");
		String editorKey = issueKey(team, editor);
		String aiKey = issueKey(team, ai);
		editing(editorKey, Instant.now(), List.of("src/pay/Pay.java"));
		// 몇 분 동안 새 보고가 없으면 빠진다.
		editing(issueKey(team, gone), Instant.now().minus(Duration.ofMinutes(6)), List.of("src/pay/Old.java"));
		// git 훅 스냅숏과 덮지 않고 합쳐진다.
		humanWork(editorKey, Instant.now().minus(Duration.ofMinutes(30)), List.of("README.md"));
		String s = "s-" + UUID.randomUUID();
		event(aiKey, "SessionStart", s, "claude-code", null, null);
		event(aiKey, "Stop", s, "claude-code", List.of("src/pay/Pay.java"), null);
		TeamInfo.Created other = createTeam("남의편집팀");
		editing(issueKey(other, addMember(other, "외부편집", "claude-code")), Instant.now(),
				List.of("src/pay/Pay.java"));

		WorkingNowView view = workingNow(team, aiKey, "src/pay/Pay.java");

		assertThat(view.entries()).extracting(WorkingNowView.Entry::memberName)
			.containsExactlyInAnyOrder("편집자", "에이아이");
		WorkingNowView.Entry human = entry(view, "편집자");
		assertThat(human.kind()).isEqualTo(WorkingNowView.HUMAN_WORK);
		assertThat(human.files()).extracting(WorkingNowView.FileItem::path)
			.containsExactly("README.md", "src/pay/Pay.java");
		assertThat(view.files()).filteredOn(WorkingNowView.FileRow::overlap)
			.extracting(WorkingNowView.FileRow::path)
			.containsExactly("src/pay/Pay.java");
		assertThat(view.lookup().workers()).extracting(WorkingNowView.Worker::memberName)
			.containsExactlyInAnyOrder("편집자", "에이아이");

		List<?> rows = http.get()
			.uri("/api/teams/{id}/sessions?memberId={m}", team.id(), editor.id())
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + team.teamKey())
			.retrieve()
			.body(List.class);
		assertThat(rows).isEmpty();
	}

	private void editing(String key, Instant at, List<String> files) {
		post("/v1/events", key, new IncomingEvent("i-" + UUID.randomUUID(), "HumanWork", "intellij", "ide-editing", at,
				null, null, null, null, null, null, null, files), Map.class);
	}

	@Test
	void queryCountStaysConstantAsMembersAndSessionsGrow() {
		TeamInfo.Created team = createTeam("쿼리팀");
		addWorkers(team, 1);
		long small = countSql(() -> workingNow(team, team.teamKey(), null));
		addWorkers(team, 4);
		long large = countSql(() -> workingNow(team, team.teamKey(), null));
		assertThat(large).isEqualTo(small);
	}

	private void addWorkers(TeamInfo.Created team, int count) {
		for (int i = 0; i < count; i++) {
			MemberInfo m = addMember(team, "팀원" + UUID.randomUUID(), "claude-code");
			String key = issueKey(team, m);
			CardView card = createCard(team, "카드" + i, m.id(), List.of("mod" + i + "/**"));
			move(card.id(), team.teamKey(), "IN_PROGRESS");
			String s = "q-" + UUID.randomUUID();
			event(key, "SessionStart", s, "codex", null, card.id());
			event(key, "Stop", s, "codex", List.of("mod" + i + "/A.java"), null);
			humanWork(key, Instant.now(), List.of("mod" + i + "/B.java"));
		}
	}

	private long countSql(Runnable action) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.clear();
		action.run();
		return statistics.getPrepareStatementCount();
	}

	private static WorkingNowView.Entry entry(WorkingNowView view, String name) {
		return view.entries().stream().filter(e -> e.memberName().equals(name)).findFirst().orElseThrow();
	}

	private WorkingNowView workingNow(TeamInfo.Created team, String key, String path) {
		return http.get()
			.uri(b -> b.path("/api/teams/{id}/working-now").queryParamIfPresent("path", java.util.Optional.ofNullable(path))
				.build(team.id()))
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve()
			.body(WorkingNowView.class);
	}

	private void humanWork(String key, Instant at, List<String> files) {
		post("/v1/events", key, new IncomingEvent("h-" + UUID.randomUUID(), "HumanWork", "git", "git-human", at, null,
				null, null, null, null, null, null, files), Map.class);
	}

	private void event(String key, String type, String sessionId, String agent, List<String> changedFiles,
			UUID cardId) {
		post("/v1/events", key, new IncomingEvent("e-" + UUID.randomUUID(), type, agent, sessionId, Instant.now(), null,
				null, null, null, null, null, null, changedFiles, cardId == null ? null : cardId.toString()),
				Map.class);
	}

	private TeamInfo.Created createTeam(String name) {
		return post("/api/teams", null, Map.of("name", name + "-" + UUID.randomUUID()), TeamInfo.Created.class);
	}

	private MemberInfo addMember(TeamInfo.Created team, String name, String agent) {
		return post("/api/teams/" + team.id() + "/members", team.teamKey(), Map.of("name", name, "agent", agent),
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
		http.patch()
			.uri("/api/cards/{id}/status", cardId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("status", status))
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
