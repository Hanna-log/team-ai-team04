package dev.teamai.intellij.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** IntelliJ 없이 도는 판단 로직 시험. */
class CoreLogicTest {

	static final Instant NOW = Instant.parse("2026-11-26T03:00:00Z");

	static WorkingNow.Worker worker(String id, String name, String agent, boolean planned, int minutesAgo) {
		return new WorkingNow.Worker(id, name, agent == null ? "HUMAN_WORK" : "AI_SESSION", agent,
				new WorkingNow.Card(1, "로그인 API 만들기"), planned, NOW.minus(Duration.ofMinutes(minutesAgo)));
	}

	@Test
	void bannerLeavesOutMyOwnWork() {
		assertTrue(Texts.banner(List.of(worker("me", "나", "claude-code", false, 1)), "me", NOW).isEmpty());
	}

	@Test
	void bannerForExactFileNamesPersonMethodCardAndTime() {
		Texts.Banner b = Texts.banner(List.of(worker("y", "김예준", "claude-code", false, 12)), "me", NOW).orElseThrow();
		assertEquals("김예준이 이 파일을 지금 고치고 있어요 · Claude Code · #1 로그인 API 만들기 · 12분 전", b.text());
		assertFalse(b.planned());
	}

	@Test
	void bannerForCardScopeOnlyIsDifferent() {
		Texts.Banner b = Texts.banner(List.of(worker("y", "김예준", null, true, 3)), "me", NOW).orElseThrow();
		assertEquals("김예준의 #1 카드 범위에 포함된 파일이에요", b.text());
		assertTrue(b.planned());
	}

	@Test
	void exactFileBeatsScopeAndOthersAreCounted() {
		Texts.Banner b = Texts
			.banner(List.of(worker("y", "김예준", null, true, 0), worker("m", "민지", null, false, 0)), "me", NOW)
			.orElseThrow();
		assertEquals("민지가 이 파일을 지금 고치고 있어요 · 직접 작업 · #1 로그인 API 만들기 · 방금 · 외 1명", b.text());
	}

	@Test
	void statusCountsWorkingMembersAndOverlaps() {
		WorkingNow view = WorkingNow.parse("""
				{"entries":[{"memberId":"a","memberName":"가","kind":"AI_SESSION"},
				 {"memberId":"a","memberName":"가","kind":"HUMAN_WORK"},
				 {"memberId":"b","memberName":"나","kind":"HUMAN_WORK"},
				 {"memberId":"c","memberName":"다","kind":"CARD_SCOPE"}],
				 "files":[{"path":"x","overlap":true},{"path":"y","overlap":false}],"lookup":null}
				""");
		assertEquals("team-ai · 작업 중 2명 · 겹침 1", Texts.status(view));
		assertEquals("team-ai · 연결 안 됨", Texts.DISCONNECTED);
	}

	@Test
	void parsesLookupWorkers() {
		WorkingNow view = WorkingNow.parse("""
				{"entries":[],"files":[],"lookup":{"path":"a","workers":[{"memberId":"y","memberName":"김예준",
				"kind":"AI_SESSION","agent":"codex","card":{"id":"c","number":7,"title":"t"},"planned":true,
				"lastActiveAt":"2026-11-26T02:00:00Z"}]}}
				""");
		WorkingNow.Worker w = view.lookup().get(0);
		assertEquals(7, w.card().number());
		assertTrue(w.planned());
		assertEquals("codex", w.agent());
	}

	@Test
	void batcherSendsAtMostOncePerMinuteAndOnlyWithEdits() {
		EditBatcher b = new EditBatcher();
		assertTrue(b.drain(NOW).isEmpty());
		b.edited("src/A.java");
		b.edited("src/A.java");
		b.edited("src/B.java");
		assertEquals(Optional.of(List.of("src/A.java", "src/B.java")), b.drain(NOW));
		b.edited("src/C.java");
		assertTrue(b.drain(NOW.plusSeconds(30)).isEmpty());
		assertEquals(Optional.of(List.of("src/C.java")), b.drain(NOW.plusSeconds(60)));
		assertTrue(b.drain(NOW.plusSeconds(200)).isEmpty());
	}

	@Test
	void batcherRetriesAfterFailure() {
		EditBatcher b = new EditBatcher();
		b.edited("a");
		List<String> sent = b.drain(NOW).orElseThrow();
		b.retry(sent);
		assertEquals(Optional.of(List.of("a")), b.drain(NOW.plusSeconds(1)));
	}

	@Test
	void repoPathsDropOutsideIgnoredAndTeamAiFiles() {
		Path root = Path.of("/work/repo");
		assertEquals("src/A.java", RepoPaths.relative(root, Path.of("/work/repo/src/A.java"), p -> false));
		assertNull(RepoPaths.relative(root, Path.of("/work/other/A.java"), p -> false));
		assertNull(RepoPaths.relative(root, Path.of("/work/repo/../other/A.java"), p -> false));
		assertNull(RepoPaths.relative(root, Path.of("/work/repo/build/out.txt"), p -> p.toString().contains("build")));
		assertNull(RepoPaths.relative(root, Path.of("/work/repo/.teamai/key"), p -> false));
	}

	@Test
	void hiddenFilesStayHidden() {
		HiddenFiles h = new HiddenFiles();
		h.hide("src/A.java");
		assertTrue(h.isHidden("src/A.java"));
		assertFalse(h.isHidden("src/B.java"));
	}

	@Test
	void configReadsKeyAndServerWithoutShowingKey(@TempDir Path dir) throws Exception {
		assertTrue(TeamAiConfig.load(dir).isEmpty());
		Files.createDirectories(dir.resolve(".teamai"));
		Files.writeString(dir.resolve(".teamai/key"), "# 기록 키\n\n  tai_m_secret  \n");
		Files.writeString(dir.resolve(".teamai/local.json"), "{\"serverUrl\":\"http://team:8080/\"}");
		TeamAiConfig c = TeamAiConfig.load(dir).orElseThrow();
		assertEquals("Bearer tai_m_secret", c.authorization());
		assertEquals("http://team:8080", c.serverUrl());
		assertEquals("http://team:5173/?tab=now", c.workingNowPage());
		assertFalse(c.toString().contains("tai_m_secret"));
	}

	@Test
	void webUrlIsReadSeparatelyFromServerUrl(@TempDir Path dir) throws Exception {
		Files.createDirectories(dir.resolve(".teamai"));
		Files.writeString(dir.resolve(".teamai/key"), "tai_m_x\n");
		Files.writeString(dir.resolve(".teamai/local.json"),
				"{\"serverUrl\":\"http://localhost:8090\",\"webUrl\":\"http://localhost:5174/\"}");
		assertEquals("http://localhost:5174/?tab=now", TeamAiConfig.load(dir).orElseThrow().workingNowPage());
		Files.writeString(dir.resolve(".teamai/local.json"), "{\"serverUrl\":\"http://localhost:8090\"}");
		assertEquals("http://localhost:8090/?tab=now", TeamAiConfig.load(dir).orElseThrow().workingNowPage());
	}

	@Test
	void editingEventCarriesPathsOnly() {
		String json = TeamAiClient.editingEvent(List.of("src/A.java"), NOW, "1");
		assertEquals("{\"eventId\":\"ide-1\",\"event\":\"HumanWork\",\"agent\":\"intellij\",\"sessionId\":\"ide-editing\","
				+ "\"occurredAt\":\"2026-11-26T03:00:00Z\",\"changedFiles\":[\"src/A.java\"]}", json);
	}

}
