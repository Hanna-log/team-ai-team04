package dev.teamai;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import dev.teamai.board.WorkingNowView;
import dev.teamai.ingest.EventService;
import dev.teamai.ingest.EventView;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.session.SessionViews;
import dev.teamai.session.StructuredSummary;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class TeamAiIntegrationTest {

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	EntityManagerFactory entityManagerFactory;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void recordStatusSeparatesDiagnosticsAndActivityAndOnlyReturnsAllowedMembers() {
		TeamInfo.Created team = createTeam("첫 기록 확인");
		MemberInfo alice = addMember(team.id(), team.teamKey(), "민수", "claude-code");
		MemberInfo bob = addMember(team.id(), team.teamKey(), "지원", "codex");
		String aliceKey = issueKey(team.id(), alice.id(), team.teamKey()).key();
		String bobKey = issueKey(team.id(), bob.id(), team.teamKey()).key();

		assertThat(recordStatus(team.id(), aliceKey)).singleElement()
			.satisfies(row -> assertThat(row.values().stream().filter(java.util.Objects::nonNull).toList())
				.containsExactly(alice.id().toString()));

		sendEvent(aliceKey, new IncomingEvent("check", "SetupCheck", null, "setup-check", null,
				"private-tool", "private/path", null, null, null, null, "private-prompt", List.of("ignored.txt")));
		assertThat(recordStatus(team.id(), aliceKey)).singleElement().satisfies(row -> {
			assertThat(row.keySet()).containsExactlyInAnyOrder("memberId", "diagnosticAt", "gitAt", "intellijAt",
					"aiAt", "unknownAt");
			assertThat(row.get("diagnosticAt")).isNotNull();
			assertThat(row.get("gitAt")).isNull();
			assertThat(row.get("intellijAt")).isNull();
			assertThat(row.get("aiAt")).isNull();
		});
		assertThat(http.get().uri("/api/teams/{id}/sessions", team.id())
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceKey).retrieve().body(List.class)).isEmpty();
		assertThat(workingNow(team.id(), aliceKey).files()).isEmpty();

		sendEvent(aliceKey, new IncomingEvent("git", "HumanWork", "git", "git-human-work", null, null, null,
				null, null, "git-hook", null, null, List.of("src/a.java"), null, null, null, null,
				new IncomingEvent.Commit("a1b2c3d", "feat: a 추가", "feat/a", List.of("src/a.java"))));
		sendEvent(aliceKey, new IncomingEvent("check-repeat", "SetupCheck", null, "setup-check", null,
				null, null, null, null, null, null, null, List.of()));
		assertThat(workingNow(team.id(), aliceKey).files()).extracting(WorkingNowView.FileRow::path)
			.containsExactly("src/a.java");
		sendEvent(bobKey, new IncomingEvent("legacy-check", "HumanWork", "git", "git-human-work", null,
				null, null, null, null, null, null, null, List.of()));
		sendEvent(bobKey, new IncomingEvent("ide-1", "HumanWork", "intellij", "ide-editing", null,
				null, null, null, null, null, null, null, List.of("src/b.java")));
		sendEvent(bobKey, new IncomingEvent("ai", "SessionStart", "codex", "codex-session", null,
				null, null, null, null, null, null, null, null));

		assertThat(recordStatus(team.id(), aliceKey)).singleElement().satisfies(row -> {
			assertThat(row.get("memberId")).isEqualTo(alice.id().toString());
			assertThat(row.get("gitAt")).isNotNull();
			assertThat(row.get("aiAt")).isNull();
		});
		assertThat(recordStatus(team.id(), team.teamKey())).hasSize(2).anySatisfy(row -> {
			assertThat(row.get("memberId")).isEqualTo(bob.id().toString());
			assertThat(row.get("diagnosticAt")).isNull();
			assertThat(row.get("gitAt")).isNull();
			assertThat(row.get("unknownAt")).isNotNull();
			assertThat(row.get("intellijAt")).isNotNull();
			assertThat(row.get("aiAt")).isNotNull();
		});
	}

	private List<Map<String, Object>> recordStatus(UUID teamId, String key) {
		return http.get().uri("/api/teams/{id}/record-status", teamId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve().body(new ParameterizedTypeReference<>() {
			});
	}

	private WorkingNowView workingNow(UUID teamId, String key) {
		return http.get().uri("/api/teams/{id}/working-now", teamId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key).retrieve().body(WorkingNowView.class);
	}

	@Test
	void teamKeysAreStoredAsHashesOnlyAndReissueRevokesOldKey() {
		TeamInfo.Created team = createTeam("해시검증팀-" + UUID.randomUUID());
		assertThat(team.teamKey()).startsWith("tai_t_");

		String storedTeamHash = jdbc.queryForObject("select team_key_hash from team where id = ?", String.class,
				team.id());
		assertThat(storedTeamHash).isNotEqualTo(team.teamKey()).hasSize(64);

		MemberInfo alice = addMember(team.id(), team.teamKey(), "민수", "claude-code");
		TeamInfo.IssuedKey firstKey = issueKey(team.id(), alice.id(), team.teamKey());
		assertThat(firstKey.key()).startsWith("tai_m_");

		String storedMemberHash = jdbc.queryForObject(
				"select key_hash from member_key where member_id = ? and revoked_at is null", String.class, alice.id());
		assertThat(storedMemberHash).isNotEqualTo(firstKey.key()).hasSize(64);

		// 개인 키로는 팀원 추가나 키 발급 불가
		assertThatThrownBy(() -> addMember(team.id(), firstKey.key(), "영희", "claude-code"))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);

		// 키 재발급 시 기존 키는 즉시 폐기
		TeamInfo.IssuedKey secondKey = issueKey(team.id(), alice.id(), team.teamKey());
		assertThat(secondKey.key()).isNotEqualTo(firstKey.key());

		assertThatThrownBy(() -> getMe(firstKey.key())).isInstanceOf(HttpClientErrorException.Unauthorized.class);
		Map<String, Object> me = getMe(secondKey.key());
		assertThat(me.get("kind")).isEqualTo("MEMBER");
	}

	@Test
	void defaultFlowDoesNotStorePromptAndAggregatesSessionFilesTestsAndSummary() {
		TeamInfo.Created team = createTeam("기록수집팀-" + UUID.randomUUID());
		MemberInfo alice = addMember(team.id(), team.teamKey(), "지민", "claude-code");
		MemberInfo bob = addMember(team.id(), team.teamKey(), "서준", "claude-code");
		String aliceKey = issueKey(team.id(), alice.id(), team.teamKey()).key();
		String bobKey = issueKey(team.id(), bob.id(), team.teamKey()).key();

		String sessionId = "sess-" + UUID.randomUUID();
		Instant t0 = Instant.now().minusSeconds(60);

		// 1. SessionStart -> UserPromptSubmit(기본: prompt 미전송) -> Read(비변경) -> Edit(변경) -> Bash 테스트 성공/실패 -> Stop
		sendEvent(aliceKey, new IncomingEvent("ev-1-" + sessionId, "SessionStart", "claude-code", sessionId, t0, null,
				null, null, null, "startup", null, null, null));
		sendEvent(aliceKey, new IncomingEvent("ev-2-" + sessionId, "UserPromptSubmit", "claude-code", sessionId,
				t0.plusSeconds(5), null, null, null, null, null, null, null, null));
		sendEvent(aliceKey, new IncomingEvent("ev-3-" + sessionId, "PostToolUse", "claude-code", sessionId,
				t0.plusSeconds(10), "Read", "server/src/main/java/dev/teamai/TeamAiServerApplication.java", null, null,
				null, null, null, null));
		sendEvent(aliceKey, new IncomingEvent("ev-4-" + sessionId, "PostToolUse", "claude-code", sessionId,
				t0.plusSeconds(15), "Edit", "server/src/main/java/dev/teamai/common/SecretMasker.java", null, null,
				null, null, null, null));
		sendEvent(aliceKey, new IncomingEvent("ev-5-" + sessionId, "PostToolUse", "claude-code", sessionId,
				t0.plusSeconds(20), "Bash", null, "./gradlew test -Dpassword=topsecret", "passed", null, null, null,
				null));
		sendEvent(aliceKey, new IncomingEvent("ev-6-" + sessionId, "PostToolUseFailure", "claude-code", sessionId,
				t0.plusSeconds(25), "Bash", null, "./gradlew check", "failed", null, null, null, null));
		sendEvent(aliceKey, new IncomingEvent("ev-7-" + sessionId, "Stop", "claude-code", sessionId, t0.plusSeconds(30),
				null, null, null, null, null, null, null, null));

		// 기본 설정에서는 DB에도 prompt가 전혀 저장되지 않는다.
		Integer promptCountInDb = jdbc.queryForObject(
				"select count(*) from agent_event where member_id = ? and session_id = ? and prompt is not null",
				Integer.class, alice.id(), sessionId);
		assertThat(promptCountInDb).isZero();

		// 요약 저장: 본인 키로만 가능, 비밀 문자열은 마스킹된다.
		assertThatThrownBy(() -> saveSummary(bobKey, sessionId, "남의 세션 요약 시도"))
			.isInstanceOf(HttpClientErrorException.NotFound.class);
		assertThatThrownBy(() -> saveSummary(team.teamKey(), sessionId, "팀 키 요약 시도"))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);

		SessionViews.Item summarized = saveSummary(aliceKey, sessionId,
				"비밀 마스킹 버그를 수정하고 테스트를 돌렸습니다. 토큰 sk-ant-secret12345678901234 는 제거했습니다.");
		assertThat(summarized.summary()).contains("[REDACTED]").doesNotContain("sk-ant-secret12345678901234");
		assertThat(summarized.structured()).isNull();

		// 팀 세션 목록 조회: 바뀐 파일에 Edit만 포함(Read 제외), 테스트 결과 집계 확인
		List<SessionViews.Item> sessions = listSessions(bobKey, team.id(), null);
		assertThat(sessions).hasSize(1);
		SessionViews.Item item = sessions.getFirst();
		assertThat(item.sessionId()).isEqualTo(sessionId);
		assertThat(item.memberName()).isEqualTo("지민");
		// 횟수·걸린 시간은 세션 주인만 본다(다른 팀원에게는 0).
		assertThat(item.promptCount()).isZero();
		assertThat(item.toolCount()).isZero();
		assertThat(item.durationSeconds()).isZero();
		SessionViews.Item own = listSessions(aliceKey, team.id(), null).getFirst();
		assertThat(own.promptCount()).isEqualTo(1);
		assertThat(own.toolCount()).isEqualTo(4);
		assertThat(item.testsPassed()).isEqualTo(1);
		assertThat(item.testsFailed()).isEqualTo(1);
		assertThat(item.lastTestResult()).isEqualTo("failed");
		assertThat(item.changedFiles()).containsExactly("server/src/main/java/dev/teamai/common/SecretMasker.java");
		assertThat(item.endedAt()).isNotNull();
		assertThat(item.closed()).isFalse();

		// 세션 상세 조회: testCommand 내 password 마스킹 확인
		SessionViews.Detail detail = sessionDetail(aliceKey, item.id());
		assertThat(detail.owner()).isTrue();
		assertThat(detail.testRuns()).hasSize(2);
		assertThat(detail.testRuns().getFirst().command()).contains("password=[REDACTED]").doesNotContain("topsecret");
		assertThat(detail.events()).allSatisfy(ev -> assertThat(ev.prompt()).isNull());

		// 최근 이벤트 연결 확인 API
		List<EventView> recent = recentEvents(aliceKey);
		assertThat(recent).hasSize(7);
	}

	@Test
	void structuredSummaryIsSanitizedStoredAndReturnedWhileFreeTextStillWorks() {
		TeamInfo.Created team = createTeam("정해진칸팀-" + UUID.randomUUID());
		MemberInfo alice = addMember(team.id(), team.teamKey(), "지민", "claude-code");
		String aliceKey = issueKey(team.id(), alice.id(), team.teamKey()).key();
		String sessionId = "sess-" + UUID.randomUUID();
		Instant t0 = Instant.now().minusSeconds(120);
		sendEvent(aliceKey, new IncomingEvent("ev-a-" + sessionId, "SessionStart", "claude-code", sessionId, t0, null,
				null, null, null, "startup", null, null, null));
		sendEvent(aliceKey, new IncomingEvent("ev-b-" + sessionId, "PostToolUse", "claude-code", sessionId,
				t0.plusSeconds(90), "Bash", null, "./gradlew test", "passed", null, null, null, null));

		Map<String, Object> structured = new java.util.HashMap<>();
		structured.put("headline", "토큰 재발급 API 추가 ".repeat(10));
		structured.put("status", "done");
		structured.put("done", List.of("재발급 API 추가", "만료 검사 추가", "테스트 추가", "넷째는 잘림"));
		structured.put("decisions", List.of("키 해시만 저장: 보안 기준 sk-ant-secret12345678901234"));
		structured.put("headsUp", List.of());
		structured.put("remaining", List.of("x".repeat(200)));
		SessionViews.Item saved = http.post()
			.uri("/v1/sessions/{sessionId}/summary", sessionId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceKey)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("structured", structured))
			.retrieve()
			.body(SessionViews.Item.class);

		StructuredSummary s = saved.structured();
		assertThat(s.headline()).hasSize(StructuredSummary.HEADLINE_MAX).endsWith("…");
		assertThat(s.status()).isEqualTo("done");
		assertThat(s.done()).containsExactly("재발급 API 추가", "만료 검사 추가", "테스트 추가");
		assertThat(s.decisions().getFirst()).contains("[REDACTED]").doesNotContain("sk-ant-secret");
		assertThat(s.headsUp()).isEmpty();
		assertThat(s.remaining().getFirst()).hasSize(StructuredSummary.ITEM_MAX);
		assertThat(saved.summary()).startsWith("토큰 재발급").contains("한 일: 재발급 API 추가");
		assertThat(saved.durationSeconds()).isEqualTo(90);

		SessionViews.Item listed = listSessions(aliceKey, team.id(), null).getFirst();
		assertThat(listed.structured()).isEqualTo(s);
		assertThat(listed.testsPassed()).isEqualTo(1);

		// 옛 자유 문장 요약으로 다시 쓰면 정해진 칸은 비워진다.
		SessionViews.Item free = saveSummary(aliceKey, sessionId, "자유 문장 요약");
		assertThat(free.summary()).isEqualTo("자유 문장 요약");
		assertThat(free.structured()).isNull();
		assertThat(sessionDetail(aliceKey, listed.id()).session().structured()).isNull();
	}

	@Test
	void sharedPromptIsVisibleToTeamAndHiddenFromOtherTeamsAndUnsharedIsNotStored() {
		TeamInfo.Created team = createTeam("원문공유팀-" + UUID.randomUUID());
		TeamInfo.Created otherTeam = createTeam("다른팀-" + UUID.randomUUID());
		MemberInfo alice = addMember(team.id(), team.teamKey(), "하늘", "claude-code");
		MemberInfo bob = addMember(team.id(), team.teamKey(), "바다", "claude-code");
		MemberInfo outsider = addMember(otherTeam.id(), otherTeam.teamKey(), "외부인", "claude-code");

		String aliceKey = issueKey(team.id(), alice.id(), team.teamKey()).key();
		String bobKey = issueKey(team.id(), bob.id(), team.teamKey()).key();
		String outsiderKey = issueKey(otherTeam.id(), outsider.id(), otherTeam.teamKey()).key();

		String sharedSessionId = "shared-" + UUID.randomUUID();
		sendEvent(aliceKey, new IncomingEvent("p-1-" + sharedSessionId, "UserPromptSubmit", "claude-code",
				sharedSessionId, Instant.now(), null, null, null, null, null, null,
				"로그인 API 고쳐줘. 테스트용 password=secret_pw_123 야.", null));

		UUID sharedSessionPk = listSessions(aliceKey, team.id(), alice.id()).getFirst().id();

		// 본인 개인 키: owner=true, 마스킹된 원문 조회 가능
		SessionViews.Detail aliceDetail = sessionDetail(aliceKey, sharedSessionPk);
		assertThat(aliceDetail.owner()).isTrue();
		assertThat(aliceDetail.events().getFirst().prompt())
			.contains("로그인 API 고쳐줘")
			.contains("password=[REDACTED]")
			.doesNotContain("secret_pw_123");

		// 같은 팀 다른 팀원 개인 키: owner=false, 원문 공유를 켠 원문은 마스킹되어 보인다
		SessionViews.Detail bobDetail = sessionDetail(bobKey, sharedSessionPk);
		assertThat(bobDetail.owner()).isFalse();
		assertThat(bobDetail.events().getFirst().prompt())
			.contains("로그인 API 고쳐줘")
			.contains("password=[REDACTED]")
			.doesNotContain("secret_pw_123");

		// 같은 팀 키: owner=false, 원문 공유를 켠 원문은 마스킹되어 보인다
		SessionViews.Detail teamDetail = sessionDetail(team.teamKey(), sharedSessionPk);
		assertThat(teamDetail.owner()).isFalse();
		assertThat(teamDetail.events().getFirst().prompt())
			.contains("로그인 API 고쳐줘")
			.contains("password=[REDACTED]")
			.doesNotContain("secret_pw_123");

		// 다른 팀 키: 403 Forbidden
		assertThatThrownBy(() -> sessionDetail(outsiderKey, sharedSessionPk))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);

		// 원문 공유를 끈 경우(prompt 미전송): DB에 저장되지 않는다
		String unsharedSessionId = "unshared-" + UUID.randomUUID();
		sendEvent(bobKey, new IncomingEvent("p-2-" + unsharedSessionId, "UserPromptSubmit", "claude-code",
				unsharedSessionId, Instant.now(), null, null, null, null, null, null, null, null));

		Integer storedUnsharedCount = jdbc.queryForObject(
				"select count(*) from agent_event where member_id = ? and session_id = ? and prompt is not null",
				Integer.class, bob.id(), unsharedSessionId);
		assertThat(storedUnsharedCount).isZero();

		UUID unsharedSessionPk = listSessions(bobKey, team.id(), bob.id()).getFirst().id();
		// 원문을 공유하지 않은 세션의 이벤트 타임라인은 주인만 본다(다른 팀원에게는 빈 목록, 주인에게는 원문 없이).
		assertThat(sessionDetail(aliceKey, unsharedSessionPk).events()).isEmpty();
		assertThat(sessionDetail(bobKey, unsharedSessionPk).events().getFirst().prompt()).isNull();
	}

	@Test
	void batchIngestDeduplicatesOutboxReplaysAndAggregatesSessionCorrectly() {
		TeamInfo.Created team = createTeam("배치팀-" + UUID.randomUUID());
		MemberInfo member = addMember(team.id(), team.teamKey(), "도윤", "claude-code");
		String memberKey = issueKey(team.id(), member.id(), team.teamKey()).key();

		String sessionId = "batch-" + UUID.randomUUID();
		Instant t0 = Instant.now().minusSeconds(40);
		List<IncomingEvent> batch = List.of(
				new IncomingEvent("b-1-" + sessionId, "SessionStart", "claude-code", sessionId, t0, null, null, null,
						null, "startup", null, null, null),
				new IncomingEvent("b-2-" + sessionId, "PostToolUse", "claude-code", sessionId, t0.plusSeconds(5),
						"Write", "web/src/App.tsx", null, null, null, null, null, null),
				new IncomingEvent("b-3-" + sessionId, "PostToolUse", "claude-code", sessionId, t0.plusSeconds(10),
						"Edit", "web/src/App.tsx", null, null, null, null, null, null),
				new IncomingEvent("b-4-" + sessionId, "SessionEnd", "claude-code", sessionId, t0.plusSeconds(15), null,
						null, null, null, null, "exit", null, null),
				new IncomingEvent("", "InvalidEvent", "claude-code", sessionId, t0, null, null, null, null, null, null,
						null, null));

		EventService.Result first = sendBatch(memberKey, batch);
		assertThat(first.accepted()).isEqualTo(4);
		assertThat(first.duplicates()).isZero();
		assertThat(first.rejected()).isEqualTo(1);

		// outbox 재전송 시 중복 이벤트는 무시되고 세션 집계가 중복 증가하지 않는다.
		EventService.Result replay = sendBatch(memberKey, batch);
		assertThat(replay.accepted()).isZero();
		assertThat(replay.duplicates()).isEqualTo(4);
		assertThat(replay.rejected()).isEqualTo(1);

		SessionViews.Item item = listSessions(memberKey, team.id(), member.id()).getFirst();
		assertThat(item.closed()).isTrue();
		assertThat(item.toolCount()).isEqualTo(2);

		SessionViews.Detail detail = sessionDetail(memberKey, item.id());
		assertThat(detail.files()).hasSize(1);
		assertThat(detail.files().getFirst().path()).isEqualTo("web/src/App.tsx");
		assertThat(detail.files().getFirst().changeCount()).isEqualTo(2);
	}

	@Test
	void lateLifecycleEventsAndSnapshotsStayInTimelineWithoutOverwritingNewerValues() {
		TeamInfo.Created team = createTeam("지연 이벤트 팀");
		MemberInfo member = addMember(team.id(), team.teamKey(), "도윤", "claude-code");
		String key = issueKey(team.id(), member.id(), team.teamKey()).key();
		String session = "late-" + UUID.randomUUID();
		Instant start = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.SECONDS);

		sendEvent(key, lifecycleEvent(session, "SessionStart", start.plusSeconds(1), null));
		sendEvent(key, lifecycleEvent(session, "Stop", start.plusSeconds(2), List.of("first.txt")));
		UUID pk = listSessions(key, team.id(), member.id()).getFirst().id();
		assertThat(sessionDetail(key, pk).session().closed()).isFalse();
		assertThat(sessionDetail(key, pk).session().changedFiles()).containsExactly("first.txt");

		sendEvent(key, lifecycleEvent(session, "SessionEnd", start.plusSeconds(5), null));
		assertThat(sessionDetail(key, pk).session().changedFiles()).containsExactly("first.txt");
		sendEvent(key, lifecycleEvent(session, "Stop", start.plusSeconds(4), List.of()));
		sendEvent(key, lifecycleEvent(session, "SessionStart", start, null));
		assertThat(sessionDetail(key, pk).session().closed()).isTrue();
		sendEvent(key, lifecycleEvent(session, "SessionEnd", start.plusSeconds(3), List.of("stale.txt")));
		SessionViews.Detail closed = sessionDetail(key, pk);
		assertThat(closed.session().closed()).isTrue();
		assertThat(closed.session().changedFiles()).isEmpty();
		assertThat(closed.session().endedAt()).isEqualTo(start.plusSeconds(5));
		assertThat(closed.events()).extracting(EventView::event)
			.containsExactly("SessionStart", "SessionStart", "Stop", "SessionEnd", "Stop", "SessionEnd");

		sendEvent(key, lifecycleEvent(session, "SessionStart", start.plusSeconds(7), null));
		sendEvent(key, lifecycleEvent(session, "SessionEnd", start.plusSeconds(6), List.of("reopened.txt")));
		SessionViews.Detail reopened = sessionDetail(key, pk);
		assertThat(reopened.session().closed()).isFalse();
		assertThat(reopened.session().changedFiles()).containsExactly("reopened.txt");
		assertThat(reopened.session().lastEventAt()).isEqualTo(start.plusSeconds(7));
	}

	@Test
	void equalTimeEndWinsOverStartAndStopInEitherDeliveryOrder() {
		TeamInfo.Created team = createTeam("동시 이벤트 팀");
		MemberInfo member = addMember(team.id(), team.teamKey(), "도윤", "claude-code");
		String key = issueKey(team.id(), member.id(), team.teamKey()).key();
		Instant at = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(1);

		for (boolean endFirst : List.of(false, true)) {
			String session = "tie-" + endFirst;
			IncomingEvent start = lifecycleEvent(session, "SessionStart", at, null);
			IncomingEvent stop = lifecycleEvent(session, "Stop", at, List.of("stop.txt"));
			IncomingEvent end = lifecycleEvent(session, "SessionEnd", at, List.of("end.txt"));
			assertThat(sendBatch(key, endFirst ? List.of(end, stop, start) : List.of(start, stop, end)).accepted())
				.isEqualTo(3);
		}

		assertThat(listSessions(key, team.id(), member.id())).hasSize(2).allSatisfy(item -> {
			assertThat(item.closed()).isTrue();
			assertThat(item.changedFiles()).containsExactly("end.txt");
			assertThat(sessionDetail(key, item.id()).events()).extracting(EventView::event)
				.containsExactlyInAnyOrder("SessionStart", "Stop", "SessionEnd");
		});
	}

	@Test
	void snapshotKeepsNewerEditsAndCurrentWorkSurvivesLateEnd() {
		TeamInfo.Created team = createTeam("현재 작업 팀");
		MemberInfo member = addMember(team.id(), team.teamKey(), "도윤", "claude-code");
		String key = issueKey(team.id(), member.id(), team.teamKey()).key();
		String session = "current-" + UUID.randomUUID();
		Instant at = Instant.now().plusSeconds(120).truncatedTo(ChronoUnit.SECONDS);
		sendEvent(key, lifecycleEvent(session, "SessionStart", at.plusNanos(300), null));
		sendEvent(key, new IncomingEvent(UUID.randomUUID().toString(), "PostToolUse", "claude-code", session,
				at.plusNanos(200), "Edit", "newer.txt", null, null, null, null, null, null));
		sendEvent(key, lifecycleEvent(session, "SessionEnd", at.plusNanos(100), List.of()));
		sendEvent(key, new IncomingEvent(UUID.randomUUID().toString(), "PostToolUse", "claude-code", session,
				at, "Edit", "older.txt", null, null, null, null, null, null));

		SessionViews.Item item = listSessions(key, team.id(), member.id()).getFirst();
		assertThat(item.closed()).isFalse();
		assertThat(item.changedFiles()).containsExactly("newer.txt");
		assertThat(item.toolCount()).isEqualTo(2);
		WorkingNowView current = http.get().uri("/api/teams/{id}/working-now", team.id())
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key).retrieve().body(WorkingNowView.class);
		assertThat(current.entries()).singleElement().satisfies(entry -> {
			assertThat(entry.kind()).isEqualTo(WorkingNowView.AI_SESSION);
			assertThat(entry.files()).extracting(WorkingNowView.FileItem::path).containsExactly("newer.txt");
		});
	}

	private static IncomingEvent lifecycleEvent(String session, String type, Instant occurredAt, List<String> files) {
		return new IncomingEvent(UUID.randomUUID().toString(), type, "claude-code", session, occurredAt,
				null, null, null, null, null, null, null, files);
	}

	@Test
	void sessionListAndDetailSqlCountDoesNotGrowWithMembersAndSessions() {
		// 1) 기준선: 팀원 1명, 세션 1개(바뀐 파일 1개, 테스트 실행 1건, 이벤트 5건)
		TeamInfo.Created smallTeam = createTeam("쿼리기준팀-" + UUID.randomUUID());
		MemberInfo solo = addMember(smallTeam.id(), smallTeam.teamKey(), "민준", "claude-code");
		String soloKey = issueKey(smallTeam.id(), solo.id(), smallTeam.teamKey()).key();
		recordSampleSession(soloKey, "solo-" + UUID.randomUUID(), Instant.now().minusSeconds(300), 1, 1);

		UUID soloSessionPk = listSessions(soloKey, smallTeam.id(), null).getFirst().id();

		long smallListSql = countExecutedSql(() -> {
			List<SessionViews.Item> result = listSessions(soloKey, smallTeam.id(), null);
			assertThat(result).hasSize(1);
		});
		long smallMemberListSql = countExecutedSql(() -> {
			List<SessionViews.Item> result = listSessions(soloKey, smallTeam.id(), solo.id());
			assertThat(result).hasSize(1);
		});
		long smallDetailSql = countExecutedSql(() -> {
			SessionViews.Detail detail = sessionDetail(soloKey, soloSessionPk);
			assertThat(detail.files()).hasSize(1);
			assertThat(detail.testRuns()).hasSize(1);
			assertThat(detail.events()).hasSize(5);
		});

		// 2) 확장: 팀원 6명, 세션 20개(세션당 바뀐 파일·테스트 실행·이벤트 다수)
		TeamInfo.Created largeTeam = createTeam("쿼리확장팀-" + UUID.randomUUID());
		List<MemberInfo> members = new ArrayList<>();
		List<String> memberKeys = new ArrayList<>();
		for (int m = 1; m <= 6; m++) {
			MemberInfo member = addMember(largeTeam.id(), largeTeam.teamKey(), "팀원" + m, "claude-code");
			members.add(member);
			memberKeys.add(issueKey(largeTeam.id(), member.id(), largeTeam.teamKey()).key());
		}

		Instant base = Instant.now().minusSeconds(600);
		String richSessionId = "rich-0-" + UUID.randomUUID();
		recordSampleSession(memberKeys.getFirst(), richSessionId, base, 5, 4);
		for (int s = 1; s < 20; s++) {
			String key = memberKeys.get(s % memberKeys.size());
			recordSampleSession(key, "sess-" + s + "-" + UUID.randomUUID(), base.plusSeconds(s * 10L), 3, 2);
		}

		String readerKey = memberKeys.getFirst();
		UUID firstMemberId = members.getFirst().id();
		UUID richSessionPk = listSessions(readerKey, largeTeam.id(), null)
			.stream()
			.filter(it -> it.sessionId().equals(richSessionId))
			.findFirst()
			.orElseThrow()
			.id();

		long largeListSql = countExecutedSql(() -> {
			List<SessionViews.Item> result = listSessions(readerKey, largeTeam.id(), null);
			assertThat(result).hasSize(20);
		});
		long largeMemberListSql = countExecutedSql(() -> {
			List<SessionViews.Item> result = listSessions(readerKey, largeTeam.id(), firstMemberId);
			assertThat(result).hasSize(4);
		});
		long largeDetailSql = countExecutedSql(() -> {
			SessionViews.Detail detail = sessionDetail(readerKey, richSessionPk);
			assertThat(detail.files()).hasSize(5);
			assertThat(detail.testRuns()).hasSize(4);
			assertThat(detail.events()).hasSize(12);
		});

		assertThat(smallListSql).isBetween(1L, 7L);
		assertThat(largeListSql).isEqualTo(smallListSql);
		assertThat(smallMemberListSql).isBetween(1L, 7L);
		assertThat(largeMemberListSql).isEqualTo(smallMemberListSql);
		assertThat(smallDetailSql).isBetween(1L, 8L);
		assertThat(largeDetailSql).isEqualTo(smallDetailSql);
	}

	@Test
	void gitHookTracksBashAndCommittedFilesWhileIgnoringPreExistingDirtyAndOutsideFilesWithFallback(
			@TempDir Path tempDir) throws Exception {
		TeamInfo.Created team = createTeam("깃변경추적팀-" + UUID.randomUUID());
		MemberInfo member = addMember(team.id(), team.teamKey(), "서연", "claude-code");
		String memberKey = issueKey(team.id(), member.id(), team.teamKey()).key();

		Path gitRepo = tempDir.resolve("repo");
		Path outsideDir = tempDir.resolve("outside");
		Files.createDirectories(gitRepo.resolve("src"));
		Files.createDirectories(outsideDir);

		runCommand(gitRepo, "git", "init", "-q");
		runCommand(gitRepo, "git", "config", "user.email", "seoyeon@example.com");
		runCommand(gitRepo, "git", "config", "user.name", "Seoyeon");
		Files.writeString(gitRepo.resolve("already-dirty.txt"), "v1\n");
		Files.writeString(gitRepo.resolve("src/bash-edited.txt"), "before\n");
		Files.writeString(gitRepo.resolve("src/committed.txt"), "before\n");
		runCommand(gitRepo, "git", "add", ".");
		runCommand(gitRepo, "git", "commit", "-qm", "initial");

		// 세션 시작 전부터 이미 수정·추가돼 있던 파일
		Files.writeString(gitRepo.resolve("already-dirty.txt"), "dirty-before-session\n");
		Files.writeString(gitRepo.resolve("already-untracked.txt"), "untracked-before-session\n");

		Files.createDirectories(gitRepo.resolve(".teamai"));
		Files.writeString(gitRepo.resolve(".teamai/local.json"), "{\"summary\":false}\n");

		String gitSessionId = "git-sess-" + UUID.randomUUID();
		runSendHook(gitRepo, memberKey, "SessionStart", """
				{"session_id":"%s","source":"startup"}
				""".formatted(gitSessionId), Map.of());

		// 1) Bash로 수정·생성한 미커밋 파일 (도구 이벤트에 file_path 없음)
		Files.writeString(gitRepo.resolve("src/bash-edited.txt"), "after-bash\n");
		Files.writeString(gitRepo.resolve("src/bash-created.txt"), "new-from-bash\n");
		runSendHook(gitRepo, memberKey, "PostToolUse", """
				{"session_id":"%s","tool_name":"Bash","tool_input":{"command":"sed -i '' 's/before/after-bash/' src/bash-edited.txt"}}
				""".formatted(gitSessionId), Map.of());

		// 2) 세션 중에 생성한 커밋에 포함된 파일
		Files.writeString(gitRepo.resolve("src/committed.txt"), "committed-in-session\n");
		runCommand(gitRepo, "git", "add", "src/committed.txt");
		runCommand(gitRepo, "git", "commit", "-qm", "update committed.txt");

		// 3) 저장소 바깥 임시 폴더에 쓴 파일
		Path outsideFile = outsideDir.resolve("agent-temp.txt");
		Files.writeString(outsideFile, "outside\n");
		runSendHook(gitRepo, memberKey, "PostToolUse", """
				{"session_id":"%s","tool_name":"Bash","tool_input":{"command":"echo outside > %s"}}
				""".formatted(gitSessionId, outsideFile), Map.of());

		// Stop 후 SessionEnd까지 두 번 보내도 changeCount가 중복 증가하지 않아야 한다
		runSendHook(gitRepo, memberKey, "Stop", """
				{"session_id":"%s"}
				""".formatted(gitSessionId), Map.of());
		runSendHook(gitRepo, memberKey, "SessionEnd", """
				{"session_id":"%s","reason":"exit"}
				""".formatted(gitSessionId), Map.of());

		SessionViews.Item gitSession = listSessions(memberKey, team.id(), member.id()).stream()
			.filter(s -> s.sessionId().equals(gitSessionId))
			.findFirst()
			.orElseThrow();
		assertThat(gitSession.changedFiles()).containsExactlyInAnyOrder(
				"src/bash-edited.txt", "src/bash-created.txt", "src/committed.txt");

		SessionViews.Detail gitDetail = sessionDetail(memberKey, gitSession.id());
		assertThat(gitDetail.files()).extracting(SessionViews.FileChange::path)
			.containsExactlyInAnyOrder("src/bash-edited.txt", "src/bash-created.txt", "src/committed.txt");
		assertThat(gitDetail.files()).allSatisfy(f -> assertThat(f.changeCount()).isEqualTo(1));

		// 비-git 디렉터리에서는 기존 도구 이벤트(Edit 등) 방식으로 돌아간다
		Path nonGitDir = tempDir.resolve("non-git");
		Files.createDirectories(nonGitDir.resolve("src"));
		Files.createDirectories(nonGitDir.resolve(".teamai"));
		Files.writeString(nonGitDir.resolve(".teamai/local.json"), "{\"summary\":false}\n");
		Path fallbackTarget = nonGitDir.resolve("src/fallback.txt");
		Files.writeString(fallbackTarget, "fallback\n");

		String nonGitSessionId = "nongit-sess-" + UUID.randomUUID();
		runSendHook(nonGitDir, memberKey, "SessionStart", """
				{"session_id":"%s","source":"startup"}
				""".formatted(nonGitSessionId), Map.of());
		runSendHook(nonGitDir, memberKey, "PostToolUse", """
				{"session_id":"%s","tool_name":"Edit","tool_input":{"file_path":"%s"}}
				""".formatted(nonGitSessionId, fallbackTarget), Map.of());
		runSendHook(nonGitDir, memberKey, "SessionEnd", """
				{"session_id":"%s","reason":"exit"}
				""".formatted(nonGitSessionId), Map.of());

		SessionViews.Item nonGitSession = listSessions(memberKey, team.id(), member.id()).stream()
			.filter(s -> s.sessionId().equals(nonGitSessionId))
			.findFirst()
			.orElseThrow();
		assertThat(nonGitSession.changedFiles()).containsExactly("src/fallback.txt");
	}

	@Test
	void changedFilesKeepOnlyRepoRelativePathsWithoutSecretMaskingWhileFreeTextStaysMasked(@TempDir Path tempDir)
			throws Exception {
		TeamInfo.Created team = createTeam("상대경로보존팀-" + UUID.randomUUID());
		MemberInfo member = addMember(team.id(), team.teamKey(), "윤아", "claude-code");
		String memberKey = issueKey(team.id(), member.id(), team.teamKey()).key();

		Path repoDir = tempDir.resolve("repo");
		Path outsideTempDir = tempDir.resolve("claude-tmp-a1b2c3d4e5f60123456789abcdef0123");
		Files.createDirectories(repoDir.resolve("src/migrations"));
		Files.createDirectories(repoDir.resolve("src/auth"));
		Files.createDirectories(repoDir.resolve(".teamai"));
		Files.createDirectories(outsideTempDir);
		Files.writeString(repoDir.resolve(".teamai/local.json"), "{\"sharePrompts\":true,\"summary\":false}\n");

		runCommand(repoDir, "git", "init", "-q");
		runCommand(repoDir, "git", "config", "user.email", "yuna@example.com");
		runCommand(repoDir, "git", "config", "user.name", "Yuna");
		Files.writeString(repoDir.resolve("README.md"), "init\n");
		runCommand(repoDir, "git", "add", "README.md");
		runCommand(repoDir, "git", "commit", "-qm", "init");

		String sessionId = "path-sess-" + UUID.randomUUID();
		runSendHook(repoDir, memberKey, "SessionStart", """
				{"session_id":"%s","source":"startup"}
				""".formatted(sessionId), Map.of());

		// 원문(자유 텍스트)의 비밀값은 계속 가려져야 한다
		runSendHook(repoDir, memberKey, "UserPromptSubmit", """
				{"session_id":"%s","prompt":"마이그레이션 추가해줘. api_key=my_secret_key_98765"}
				""".formatted(sessionId), Map.of());

		// 1) 저장소 밖 임시 폴더 파일을 Write 도구로 수정 -> 버려져야 한다
		Path outsideFile = outsideTempDir.resolve("plan.md");
		Files.writeString(outsideFile, "temp plan\n");
		runSendHook(repoDir, memberKey, "PostToolUse", """
				{"session_id":"%s","tool_name":"Write","tool_input":{"file_path":"%s"}}
				""".formatted(sessionId, outsideFile), Map.of());

		// 2) 저장소 안 상대 경로에 해시·토큰처럼 보이는 조각이 있어도 [REDACTED]로 가리지 않아야 한다
		String hashMigrationRel = "src/migrations/20261125_a1b2c3d4e5f60123456789abcdef0123.sql";
		String tokenFileRel = "src/auth/token=validator.ts";
		Path hashMigrationFile = repoDir.resolve(hashMigrationRel);
		Path tokenFile = repoDir.resolve(tokenFileRel);
		Files.writeString(hashMigrationFile, "select 1;\n");
		Files.writeString(tokenFile, "export const ok = true;\n");

		runSendHook(repoDir, memberKey, "PostToolUse", """
				{"session_id":"%s","tool_name":"Write","tool_input":{"file_path":"%s"}}
				""".formatted(sessionId, hashMigrationFile), Map.of());

		// 테스트 명령(자유 텍스트)의 비밀값은 계속 가려져야 한다
		runSendHook(repoDir, memberKey, "PostToolUse", """
				{"session_id":"%s","tool_name":"Bash","tool_input":{"command":"./gradlew test -Dtoken=cli_secret_value"}}
				""".formatted(sessionId), Map.of());

		runSendHook(repoDir, memberKey, "SessionEnd", """
				{"session_id":"%s","reason":"exit"}
				""".formatted(sessionId), Map.of());

		// 요약(자유 텍스트)의 비밀값도 계속 가려져야 한다
		saveSummary(memberKey, sessionId, "마이그레이션 파일을 추가했습니다. 키 sk-ant-secret12345678901234 확인.");

		SessionViews.Item item = listSessions(memberKey, team.id(), member.id()).stream()
			.filter(s -> s.sessionId().equals(sessionId))
			.findFirst()
			.orElseThrow();
		assertThat(item.changedFiles()).containsExactlyInAnyOrder(hashMigrationRel, tokenFileRel);
		assertThat(item.changedFiles()).allSatisfy(p -> assertThat(p).doesNotContain("[REDACTED]"));

		SessionViews.Detail detail = sessionDetail(memberKey, item.id());
		assertThat(detail.session().summary()).contains("[REDACTED]").doesNotContain("sk-ant-secret12345678901234");
		assertThat(detail.testRuns().getFirst().command()).contains("token=[REDACTED]")
			.doesNotContain("cli_secret_value");
		assertThat(detail.events())
			.filteredOn(ev -> "UserPromptSubmit".equals(ev.event()))
			.singleElement()
			.satisfies(ev -> assertThat(ev.prompt()).contains("api_key=[REDACTED]").doesNotContain("my_secret_key_98765"));
		assertThat(detail.events()).allSatisfy(ev -> {
			if (ev.filePath() != null) {
				assertThat(ev.filePath()).doesNotStartWith("/").doesNotContain("[REDACTED]");
			}
		});

		// 구버전 훅이 직접 서버로 저장소 밖 경로나 ../ 경로를 보내더라도 서버가 버리고 저장소 상대 경로만 남긴다
		String legacySessionId = "legacy-path-" + UUID.randomUUID();
		Instant now = Instant.now();
		String unmaskedFixtureRel = "src/sk-mock-fixture-1234567890abcdef.json";
		sendBatch(memberKey, List.of(
				new IncomingEvent("leg-1-" + legacySessionId, "PostToolUse", "claude-code", legacySessionId, now,
						"Write", "/var/folders/zz/claude-a1b2c3d4e5f60123456789abcdef0123/outside.txt", null, null,
						null, null, null, null),
				new IncomingEvent("leg-2-" + legacySessionId, "PostToolUse", "claude-code", legacySessionId,
						now.plusSeconds(1), "Edit", "../outside-parent.txt", null, null, null, null, null, null),
				new IncomingEvent("leg-3-" + legacySessionId, "PostToolUse", "claude-code", legacySessionId,
						now.plusSeconds(2), "Edit", "./" + unmaskedFixtureRel, null, null, null, null, null, null)));

		SessionViews.Item legacyItem = listSessions(memberKey, team.id(), member.id()).stream()
			.filter(s -> s.sessionId().equals(legacySessionId))
			.findFirst()
			.orElseThrow();
		assertThat(legacyItem.changedFiles()).containsExactly(unmaskedFixtureRel);
	}

	@Test
	void emptyExitOnlySessionDoesNotGenerateSummaryWhileActiveSessionDoes(@TempDir Path tempDir) throws Exception {
		TeamInfo.Created team = createTeam("빈세션요약생략팀-" + UUID.randomUUID());
		MemberInfo member = addMember(team.id(), team.teamKey(), "준호", "claude-code");
		String memberKey = issueKey(team.id(), member.id(), team.teamKey()).key();

		Path fakeBinDir = tempDir.resolve("bin");
		Files.createDirectories(fakeBinDir);
		Path claudeCallsLog = tempDir.resolve("claude-calls.log");
		Path fakeClaude = fakeBinDir.resolve("claude");
		Files.writeString(fakeClaude, """
				#!/usr/bin/env bash
				ONE_LINE="$(printf '%%s' "$*" | tr '\\r\\n' '  ')"
				printf 'CALLED:%%s\\n' "$ONE_LINE" >> "%s"
				printf '모의 에이전트 요약 문장입니다.\\n'
				""".formatted(claudeCallsLog));
		fakeClaude.toFile().setExecutable(true);

		String pathWithFakeClaude = fakeBinDir.toAbsolutePath() + ":" + System.getenv("PATH");
		Map<String, String> hookEnv = Map.of("PATH", pathWithFakeClaude);

		Path projectDir = tempDir.resolve("project");
		Files.createDirectories(projectDir.resolve(".teamai"));

		// 1) /exit 로컬 명령과 메타 안내만 있는 빈 세션 대화 흐름
		Path slashExitTranscript = tempDir.resolve("slash-exit.jsonl");
		Files.writeString(slashExitTranscript, """
				{"type":"queue-operation","operation":"dequeue"}
				{"type":"user","isMeta":true,"message":{"role":"user","content":"<local-command-caveat>Caveat: The messages below were generated by the user while running local commands.</local-command-caveat>"}}
				{"type":"user","message":{"role":"user","content":"<command-name>/exit</command-name>\\n<command-message>exit</command-message>\\n<command-args></command-args>"}}
				{"type":"user","message":{"role":"user","content":"<local-command-stdout>See ya!</local-command-stdout>"}}
				""");

		String slashExitSessionId = "empty-slash-" + UUID.randomUUID();
		runSendHook(projectDir, memberKey, "SessionStart", """
				{"session_id":"%s","source":"startup"}
				""".formatted(slashExitSessionId), hookEnv);
		runSendHook(projectDir, memberKey, "SessionEnd", """
				{"session_id":"%s","reason":"prompt_input_exit","transcript_path":"%s"}
				""".formatted(slashExitSessionId, slashExitTranscript), hookEnv);

		// 2) 단순 exit 입력과 인사말만 있고 실제 프롬프트·도구 사용이 없는 세션
		Path plainExitTranscript = tempDir.resolve("plain-exit.jsonl");
		Files.writeString(plainExitTranscript, """
				{"type":"user","message":{"role":"user","content":"exit"}}
				{"type":"assistant","message":{"role":"assistant","content":[{"type":"text","text":"안녕히 가세요."}]}}
				""");

		String plainExitSessionId = "empty-plain-" + UUID.randomUUID();
		runSendHook(projectDir, memberKey, "SessionStart", """
				{"session_id":"%s","source":"startup"}
				""".formatted(plainExitSessionId), hookEnv);
		runSendHook(projectDir, memberKey, "SessionEnd", """
				{"session_id":"%s","reason":"exit","transcript_path":"%s"}
				""".formatted(plainExitSessionId, plainExitTranscript), hookEnv);

		// 3) 실제 사용자 프롬프트가 있는 세션은 요약을 생성·저장한다
		Path activeTranscript = tempDir.resolve("active.jsonl");
		Files.writeString(activeTranscript, """
				{"type":"user","message":{"role":"user","content":"로그인 유효성 검사를 추가해줘"}}
				{"type":"assistant","message":{"role":"assistant","content":[{"type":"text","text":"검사를 추가했습니다."}]}}
				""");

		String activeSessionId = "active-" + UUID.randomUUID();
		runSendHook(projectDir, memberKey, "SessionStart", """
				{"session_id":"%s","source":"startup"}
				""".formatted(activeSessionId), hookEnv);
		runSendHook(projectDir, memberKey, "SessionEnd", """
				{"session_id":"%s","reason":"exit","transcript_path":"%s"}
				""".formatted(activeSessionId, activeTranscript), hookEnv);

		SessionViews.Item summarized = awaitSessionSummary(memberKey, team.id(), member.id(), activeSessionId);
		assertThat(summarized.summary()).isEqualTo("모의 에이전트 요약 문장입니다.");

		List<String> claudeCalls = Files.readAllLines(claudeCallsLog);
		assertThat(claudeCalls).hasSize(1);
		assertThat(claudeCalls.getFirst()).contains("로그인 유효성 검사를 추가해줘").doesNotContain("See ya!");

		List<SessionViews.Item> allSessions = listSessions(memberKey, team.id(), member.id());
		assertThat(allSessions)
			.filteredOn(s -> s.sessionId().equals(slashExitSessionId) || s.sessionId().equals(plainExitSessionId))
			.hasSize(2)
			.allSatisfy(s -> assertThat(s.summary()).isNull());
	}

	@Test
	void summaryExcludesSystemRemindersMetaAndCommandNoticesAndDisablesClaudeSettingSources(@TempDir Path tempDir)
			throws Exception {
		TeamInfo.Created team = createTeam("요약지침분리팀-" + UUID.randomUUID());
		MemberInfo member = addMember(team.id(), team.teamKey(), "해인", "claude-code");
		String memberKey = issueKey(team.id(), member.id(), team.teamKey()).key();

		Path fakeBinDir = tempDir.resolve("bin");
		Files.createDirectories(fakeBinDir);
		Path capturedEnvFile = tempDir.resolve("claude-env.txt");
		Path capturedArgsFile = tempDir.resolve("claude-args.txt");
		Path fakeClaude = fakeBinDir.resolve("claude");
		Files.writeString(fakeClaude, """
				#!/usr/bin/env bash
				printf '%%s' "${TEAMAI_SUMMARY:-}" > "%s"
				for arg in "$@"; do
				  printf 'ARG:<<%%s>>\\n' "$arg" >> "%s"
				done
				printf '정제된 요약 결과입니다.\\n'
				""".formatted(capturedEnvFile, capturedArgsFile));
		fakeClaude.toFile().setExecutable(true);

		Map<String, String> hookEnv = Map.of("PATH", fakeBinDir.toAbsolutePath() + ":" + System.getenv("PATH"));
		Path projectDir = tempDir.resolve("project");
		Files.createDirectories(projectDir.resolve(".teamai"));

		Path transcript = tempDir.resolve("mixed-transcript.jsonl");
		Files.writeString(transcript, """
				{"type":"user","message":{"role":"user","content":[{"type":"text","text":"<system-reminder>\\n# claudeMd\\nContents of ~/.claude/CLAUDE.md: 요약 작성 규칙, PDF 변환 규칙\\n</system-reminder>"},{"type":"text","text":"세션 목록 조회 쿼리를 최적화해줘"}]}}
				{"type":"user","isMeta":true,"message":{"role":"user","content":"메타 전용 스킬 본문: 요약 입력에서 제외되어야 함"}}
				{"type":"user","message":{"role":"user","content":"<local-command-caveat>로컬 명령 안내</local-command-caveat><command-name>/status</command-name><local-command-stdout>정상 연결됨</local-command-stdout>"}}
				{"type":"assistant","message":{"role":"assistant","content":[{"type":"tool_use","name":"Edit","input":{"file_path":"SessionService.java"}},{"type":"text","text":"쿼리를 최적화했습니다.<system-reminder>백그라운드 훅 알림</system-reminder>"}]}}
				""");

		String sessionId = "clean-summary-" + UUID.randomUUID();
		runSendHook(projectDir, memberKey, "SessionStart", """
				{"session_id":"%s","source":"startup"}
				""".formatted(sessionId), hookEnv);
		runSendHook(projectDir, memberKey, "SessionEnd", """
				{"session_id":"%s","reason":"exit","transcript_path":"%s"}
				""".formatted(sessionId, transcript), hookEnv);

		SessionViews.Item summarized = awaitSessionSummary(memberKey, team.id(), member.id(), sessionId);
		assertThat(summarized.summary()).isEqualTo("정제된 요약 결과입니다.");

		assertThat(Files.readString(capturedEnvFile)).isEqualTo("1");
		String argsDump = Files.readString(capturedArgsFile);
		assertThat(argsDump)
			.contains("ARG:<<-p>>")
			.contains("ARG:<<--safe-mode>>")
			.contains("ARG:<<--setting-sources>>\nARG:<<>>")
			.contains("ARG:<<--no-session-persistence>>")
			.contains("ARG:<<--tools>>\nARG:<<>>")
			.contains("ARG:<<-->>")
			.contains("세션 목록 조회 쿼리를 최적화해줘")
			.contains("[도구 Edit] SessionService.java")
			.contains("쿼리를 최적화했습니다.")
			.doesNotContain("<system-reminder>")
			.doesNotContain("요약 작성 규칙, PDF 변환 규칙")
			.doesNotContain("메타 전용 스킬 본문")
			.doesNotContain("로컬 명령 안내")
			.doesNotContain("/status")
			.doesNotContain("정상 연결됨")
			.doesNotContain("백그라운드 훅 알림");
	}

	private void recordSampleSession(String memberKey, String sessionId, Instant t0, int fileCount, int testRunCount) {
		List<IncomingEvent> batch = new ArrayList<>();
		int seq = 1;
		batch.add(new IncomingEvent("ev-" + (seq++) + "-" + sessionId, "SessionStart", "claude-code", sessionId, t0,
				null, null, null, null, "startup", null, null, null));
		batch.add(new IncomingEvent("ev-" + (seq++) + "-" + sessionId, "UserPromptSubmit", "claude-code", sessionId,
				t0.plusSeconds(seq), null, null, null, null, null, null, "세션 쿼리 수 검증 프롬프트", null));
		for (int f = 1; f <= fileCount; f++) {
			batch.add(new IncomingEvent("ev-" + (seq++) + "-" + sessionId, "PostToolUse", "claude-code", sessionId,
					t0.plusSeconds(seq), "Edit", "server/src/File" + f + ".java", null, null, null, null, null, null));
		}
		for (int r = 1; r <= testRunCount; r++) {
			String result = (r % 2 == 0) ? "failed" : "passed";
			String eventType = "failed".equals(result) ? "PostToolUseFailure" : "PostToolUse";
			batch.add(new IncomingEvent("ev-" + (seq++) + "-" + sessionId, eventType, "claude-code", sessionId,
					t0.plusSeconds(seq), "Bash", null, "./gradlew test", result, null, null, null, null));
		}
		batch.add(new IncomingEvent("ev-" + seq + "-" + sessionId, "SessionEnd", "claude-code", sessionId,
				t0.plusSeconds(seq + 1L), null, null, null, null, null, "exit", null, null));
		EventService.Result res = sendBatch(memberKey, batch);
		assertThat(res.accepted()).isEqualTo(batch.size());
	}

	private long countExecutedSql(Runnable action) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.clear();
		action.run();
		return statistics.getPrepareStatementCount();
	}

	private TeamInfo.Created createTeam(String name) {
		return http.post()
			.uri("/api/teams")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", name))
			.retrieve()
			.body(TeamInfo.Created.class);
	}

	private MemberInfo addMember(UUID teamId, String key, String name, String agent) {
		return http.post()
			.uri("/api/teams/{teamId}/members", teamId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", name, "agent", agent))
			.retrieve()
			.body(MemberInfo.class);
	}

	private TeamInfo.IssuedKey issueKey(UUID teamId, UUID memberId, String teamKey) {
		return http.post()
			.uri("/api/teams/{teamId}/members/{memberId}/keys", teamId, memberId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + teamKey)
			.retrieve()
			.body(TeamInfo.IssuedKey.class);
	}

	private Map<String, Object> getMe(String key) {
		return http.get()
			.uri("/api/me")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {
			});
	}

	private EventService.Result sendEvent(String memberKey, IncomingEvent event) {
		var response = http.post()
			.uri("/v1/events")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + memberKey)
			.contentType(MediaType.APPLICATION_JSON)
			.body(event)
			.retrieve()
			.toEntity(EventService.Result.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
		return response.getBody();
	}

	private EventService.Result sendBatch(String memberKey, List<IncomingEvent> events) {
		return http.post()
			.uri("/v1/events/batch")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + memberKey)
			.contentType(MediaType.APPLICATION_JSON)
			.body(events)
			.retrieve()
			.body(EventService.Result.class);
	}

	private List<EventView> recentEvents(String memberKey) {
		return http.get()
			.uri("/v1/events/recent?limit=30")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + memberKey)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {
			});
	}

	private List<SessionViews.Item> listSessions(String key, UUID teamId, UUID memberId) {
		String uri = memberId == null ? "/api/teams/" + teamId + "/sessions"
				: "/api/teams/" + teamId + "/sessions?memberId=" + memberId;
		return http.get()
			.uri(uri)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {
			});
	}

	private SessionViews.Detail sessionDetail(String key, UUID sessionPk) {
		return http.get()
			.uri("/api/sessions/{id}", sessionPk)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve()
			.body(SessionViews.Detail.class);
	}

	private SessionViews.Item saveSummary(String key, String sessionId, String summary) {
		return http.post()
			.uri("/v1/sessions/{sessionId}/summary", sessionId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("summary", summary))
			.retrieve()
			.body(SessionViews.Item.class);
	}

	private SessionViews.Item awaitSessionSummary(String key, UUID teamId, UUID memberId, String sessionId)
			throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (System.nanoTime() < deadline) {
			SessionViews.Item found = listSessions(key, teamId, memberId).stream()
				.filter(s -> s.sessionId().equals(sessionId))
				.findFirst()
				.orElse(null);
			if (found != null && found.summary() != null) {
				return found;
			}
			Thread.sleep(100);
		}
		throw new AssertionError("제한 시간 안에 세션 요약이 저장되지 않았습니다: " + sessionId);
	}

	private void runSendHook(Path projectDir, String memberKey, String eventName, String stdinJson,
			Map<String, String> extraEnv) throws IOException, InterruptedException {
		Path sendScript = Files.exists(Path.of(".teamai/hooks/send.sh"))
				? Path.of(".teamai/hooks/send.sh").toAbsolutePath().normalize()
				: Path.of("../.teamai/hooks/send.sh").toAbsolutePath().normalize();
		ProcessBuilder pb = new ProcessBuilder("bash", sendScript.toString(), eventName);
		pb.directory(projectDir.toFile());
		pb.environment().remove("TEAMAI_SUMMARY");
		pb.environment().put("CLAUDE_PROJECT_DIR", projectDir.toAbsolutePath().toString());
		pb.environment().put("TEAMAI_URL", "http://localhost:" + port);
		pb.environment().put("TEAMAI_KEY", memberKey);
		pb.environment().putAll(extraEnv);
		Process process = pb.start();
		try (OutputStream os = process.getOutputStream()) {
			os.write(stdinJson.getBytes(StandardCharsets.UTF_8));
		}
		boolean finished = process.waitFor(10, TimeUnit.SECONDS);
		assertThat(finished).isTrue();
		assertThat(process.exitValue()).isZero();
	}

	private void runCommand(Path cwd, String... command) throws IOException, InterruptedException {
		ProcessBuilder pb = new ProcessBuilder(command);
		pb.directory(cwd.toFile());
		Process process = pb.start();
		boolean finished = process.waitFor(10, TimeUnit.SECONDS);
		assertThat(finished).isTrue();
		assertThat(process.exitValue()).isZero();
	}

}
