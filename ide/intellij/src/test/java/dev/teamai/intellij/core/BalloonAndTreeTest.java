package dev.teamai.intellij.core;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static dev.teamai.intellij.core.CoreLogicTest.worker;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 풍선 알림과 트리 표시 판단 시험(IntelliJ 없이). */
class BalloonAndTreeTest {

	static final String LOGIN = "src/auth/LoginService.java";

	static WorkingNow view(WorkingNow.FileRow... rows) {
		return new WorkingNow(List.of(), 0, List.of(), List.of(rows));
	}

	static WorkingNow.FileRow exact(String path, WorkingNow.Worker... ws) {
		return new WorkingNow.FileRow(path, false, ws.length > 1, List.of(ws));
	}

	static WorkingNow.FileRow scope(String path, WorkingNow.Worker... ws) {
		return new WorkingNow.FileRow(path, true, false, List.of(ws));
	}

	@Test
	void balloonForExactFileNamesAiAndCard() {
		var b = new Balloons().firstEdit(LOGIN, view(exact(LOGIN, worker("y", "김예준", "claude-code", false, 1))), "me",
				false);
		assertEquals("겹치는 파일을 고치기 시작했어요. LoginService.java는 김예준의 AI가 #1 로그인 API 만들기 카드로 작업 중이에요.",
				b.orElseThrow().text());
		assertFalse(b.get().planned());
	}

	@Test
	void balloonForHumanWork() {
		var b = new Balloons().firstEdit(LOGIN, view(exact(LOGIN, worker("b", "팀원B", null, false, 1))), "me", false);
		assertTrue(b.orElseThrow().text().contains("팀원B이(가) 직접 고치고 있어요."));
	}

	@Test
	void balloonForCardScopeOnlyIsSeparate() {
		var b = new Balloons().firstEdit(LOGIN, view(scope("src/auth/**", worker("y", "김예준", null, true, 1))), "me",
				false);
		assertTrue(b.orElseThrow().planned());
		assertEquals("다른 팀원의 카드 범위에 있는 파일을 고치기 시작했어요. LoginService.java는 김예준의 #1 로그인 API 만들기 카드 범위에 들어 있어요.",
				b.get().text());
	}

	@Test
	void balloonLeavesOutMyOwnWorkAndUnrelatedScope() {
		var balloons = new Balloons();
		assertTrue(balloons.firstEdit(LOGIN, view(exact(LOGIN, worker("me", "나", "codex", false, 1))), "me", false)
			.isEmpty());
		assertTrue(balloons.firstEdit(LOGIN, view(scope("src/board/**", worker("y", "김예준", null, true, 1))), "me", false)
			.isEmpty());
	}

	@Test
	void balloonOncePerFileAndMuted() {
		var balloons = new Balloons();
		var v = view(exact(LOGIN, worker("y", "김예준", "claude-code", false, 1)));
		assertTrue(balloons.firstEdit(LOGIN, v, "me", false).isPresent());
		assertTrue(balloons.firstEdit(LOGIN, v, "me", false).isEmpty());
		assertTrue(new Balloons().firstEdit(LOGIN, v, "me", true).isEmpty());
	}

	@Test
	void balloonCountsMorePeople() {
		var b = new Balloons().firstEdit(LOGIN, view(exact(LOGIN, worker("y", "김예준", "claude-code", false, 1),
				worker("b", "팀원B", null, false, 5))), "me", false);
		assertTrue(b.orElseThrow().text().endsWith("작업 중이에요. (외 1명)"));
	}

	@Test
	void treeShowsOnePersonAiOrDirect() {
		Map<String, TreeBadges.Badge> badges = TreeBadges.of(view(exact(LOGIN, worker("y", "김예준", "claude-code", false, 1)),
				exact("src/board/CardService.java", worker("b", "팀원B", null, false, 1))), "me", Set.of());
		assertEquals(new TreeBadges.Badge("김예준 · AI", false), badges.get(LOGIN));
		assertEquals(new TreeBadges.Badge("팀원B · 직접", false), badges.get("src/board/CardService.java"));
	}

	@Test
	void treeShortensManyPeopleAndSkipsPlannedScope() {
		Map<String, TreeBadges.Badge> badges = TreeBadges.of(view(
				exact(LOGIN, worker("y", "김예준", "claude-code", false, 1), worker("b", "팀원B", null, false, 9)),
				scope("src/auth/**", worker("c", "팀원C", null, true, 1))), "me", Set.of());
		assertEquals("김예준 외 1명", badges.get(LOGIN).text());
		assertEquals(1, badges.size());
	}

	@Test
	void treeMarksOverlapWithMe() {
		var v = view(exact(LOGIN, worker("y", "김예준", "claude-code", false, 1), worker("me", "나", null, false, 1)),
				exact("a/B.java", worker("y", "김예준", "claude-code", false, 1)));
		Map<String, TreeBadges.Badge> badges = TreeBadges.of(v, "me", Set.of("a/B.java"));
		assertTrue(badges.get(LOGIN).mine());
		assertTrue(badges.get("a/B.java").mine());
		assertFalse(TreeBadges.of(v, "me", Set.of()).get("a/B.java").mine());
	}

	@Test
	void treeOnlyMineIsNotShown() {
		assertTrue(TreeBadges.of(view(exact(LOGIN, worker("me", "나", "codex", false, 1))), "me", Set.of()).isEmpty());
	}

	@Test
	void sameListDoesNotRedraw() {
		var v = view(exact(LOGIN, worker("y", "김예준", "claude-code", false, 1)));
		assertFalse(TreeBadges.changed(TreeBadges.of(v, "me", Set.of()), TreeBadges.of(v, "me", Set.of())));
		assertTrue(TreeBadges.changed(Map.of(), TreeBadges.of(v, "me", Set.of())));
	}

	@Test
	void parseKeepsFileRows() {
		WorkingNow v = WorkingNow.parse("""
				{"entries":[],"files":[{"path":"src/auth/**","planned":true,"overlap":false,"workers":[
				{"memberId":"y","memberName":"김예준","kind":"CARD_SCOPE","planned":true}]}]}
				""");
		assertEquals("src/auth/**", v.files().get(0).path());
		assertTrue(v.files().get(0).planned());
		assertEquals("김예준", v.files().get(0).workers().get(0).memberName());
	}

}
