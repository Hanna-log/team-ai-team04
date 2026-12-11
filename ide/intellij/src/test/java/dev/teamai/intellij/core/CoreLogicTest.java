package dev.teamai.intellij.core;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
	void batcherKeepsOnlyTheMostRecentServerLimitInOneSnapshot() {
		EditBatcher b = new EditBatcher();
		for (int i = 0; i < 600; i++) {
			b.edited("f" + String.format("%03d", i));
		}
		b.edited("f000"); // 오래된 경로를 다시 고치면 최근 것으로 남는다.
		List<String> sent = b.drain(NOW).orElseThrow();
		assertEquals(EditBatcher.MAX_FILES, sent.size());
		assertTrue(sent.contains("f000"));
		assertFalse(sent.contains("f001"));
		assertFalse(sent.contains("f100"));
		assertTrue(sent.contains("f101") && sent.contains("f599"));
		assertTrue(b.drain(NOW.plusSeconds(60)).isEmpty(), "남은 경로를 다음 보고로 나눠 보내 스냅숏을 덮지 않는다");
	}

	@Test
	void batcherSkipsPathsLongerThanServerLimit() {
		EditBatcher b = new EditBatcher();
		b.edited("a".repeat(EditBatcher.MAX_PATH_LENGTH + 1));
		b.edited("a".repeat(EditBatcher.MAX_PATH_LENGTH));
		assertEquals(1, b.drain(NOW).orElseThrow().size());
	}

	@Test
	void permanentRejectionDropsBatchSoLaterEditsStillGo() {
		EditBatcher b = new EditBatcher();
		List<List<String>> sent = new ArrayList<>();
		b.edited("bad");
		b.flush(NOW, files -> {
			sent.add(files);
			throw new TeamAiClient.Rejected(400);
		});
		b.edited("next");
		b.flush(NOW.plusSeconds(60), sent::add);
		assertEquals(List.of(List.of("bad"), List.of("next")), sent);
		assertTrue(b.drain(NOW.plusSeconds(200)).isEmpty());
	}

	@Test
	void transientFailureRetriesWithNewerEditsWithinLimit() {
		EditBatcher b = new EditBatcher();
		List<List<String>> sent = new ArrayList<>();
		for (int i = 0; i < EditBatcher.MAX_FILES; i++) {
			b.edited("old" + String.format("%03d", i));
		}
		b.flush(NOW, files -> {
			throw new IOException("연결 안 됨");
		});
		b.edited("new");
		b.flush(NOW.plusSeconds(15), sent::add);
		assertEquals(1, sent.size());
		assertEquals(EditBatcher.MAX_FILES, sent.get(0).size());
		assertTrue(sent.get(0).contains("new"));
		assertFalse(sent.get(0).contains("old000"), "넘치면 되돌린 경로 중 가장 오래된 것부터 빠진다");
	}

	@Test
	void clientTellsPermanentRejectionFromTransientFailure(@TempDir Path dir) throws Exception {
		List<Integer> statuses = new ArrayList<>(List.of(400, 401, 503, 429, 202));
		List<String> bodies = new ArrayList<>();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/v1/events", ex -> {
			bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			ex.sendResponseHeaders(statuses.remove(0), -1);
			ex.close();
		});
		server.start();
		try {
			Files.createDirectories(dir.resolve(".teamai"));
			Files.writeString(dir.resolve(".teamai/key"), "tai_m_x\n");
			Files.writeString(dir.resolve(".teamai/local.json"),
					"{\"serverUrl\":\"http://127.0.0.1:" + server.getAddress().getPort() + "\"}");
			TeamAiClient c = new TeamAiClient(TeamAiConfig.load(dir).orElseThrow());
			List<String> files = List.of("src/A.java");
			assertEquals(400, assertThrows(TeamAiClient.Rejected.class, () -> c.sendEditing(files, NOW)).status());
			assertEquals(401, assertThrows(TeamAiClient.Rejected.class, () -> c.sendEditing(files, NOW)).status());
			assertFalse(assertThrows(IOException.class, () -> c.sendEditing(files, NOW)) instanceof TeamAiClient.Rejected);
			assertFalse(assertThrows(IOException.class, () -> c.sendEditing(files, NOW)) instanceof TeamAiClient.Rejected);
			c.sendEditing(files, NOW);
			assertEquals(5, bodies.size());
		}
		finally {
			server.stop(0);
		}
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
		Files.writeString(dir.resolve(".teamai/key"), "# 개인 키\n\n  tai_m_secret  \n");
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

	@Test
	void editingEventCarriesTheKitVersionFromTheRepository(@TempDir Path dir) throws Exception {
		Files.createDirectories(dir.resolve(".teamai"));
		Files.writeString(dir.resolve(".teamai/key"), "tai_m_x\n");
		assertNull(TeamAiConfig.load(dir).orElseThrow().kitVersion());
		Files.writeString(dir.resolve(".teamai/VERSION"), "2026.12.01\n");
		TeamAiConfig c = TeamAiConfig.load(dir).orElseThrow();
		assertEquals("2026.12.01", c.kitVersion());
		String json = TeamAiClient.editingEvent(List.of("src/A.java"), NOW, "1", c.kitVersion());
		assertTrue(json.endsWith(",\"kitVersion\":\"2026.12.01\"}"));
		Files.writeString(dir.resolve(".teamai/VERSION"), "$(rm -rf /)\n");
		assertNull(TeamAiConfig.load(dir).orElseThrow().kitVersion());
	}

}
