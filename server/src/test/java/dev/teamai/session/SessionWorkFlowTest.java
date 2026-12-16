package dev.teamai.session;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.teamai.ingest.EventView;

import static org.assertj.core.api.Assertions.assertThat;

/** 다른 팀원에게 보이는 작업 흐름: 질문마다 대화 한 줄, 고친 파일(편집 도구만)과 테스트만 센다. */
class SessionWorkFlowTest {

	private static int minute = 0;

	private static EventView ev(String event, String tool, String file, String testResult) {
		return new EventView(UUID.randomUUID(), null, "s", event, "claude-code",
				Instant.parse("2026-12-10T06:00:00Z").plusSeconds(60L * minute++), null, tool, file, null, testResult,
				null, null);
	}

	@Test
	void groupsEventsIntoTurnsWithoutTimes() {
		var flow = SessionService.workFlow(List.of(ev("SessionStart", null, null, null),
				ev("UserPromptSubmit", null, null, null),
				ev("PostToolUse", "Read", "a.java", null),
				ev("PostToolUse", "Edit", "a.java", null),
				ev("PostToolUse", "Edit", "a.java", null),
				ev("PostToolUse", "Write", "b.java", null),
				ev("Stop", null, null, null),
				ev("UserPromptSubmit", null, null, null),
				ev("Stop", null, null, null),
				ev("UserPromptSubmit", null, null, null),
				ev("PostToolUse", "Bash", null, "passed"),
				ev("PostToolUse", "Bash", null, "failed")));
		assertThat(flow.turns()).containsExactly(new SessionViews.Turn(2, 0, 0), new SessionViews.Turn(0, 0, 0),
				new SessionViews.Turn(0, 2, 1));
	}

	@Test
	void noTurnsWithoutActivity() {
		assertThat(SessionService.workFlow(List.of(ev("SessionStart", null, null, null)))).isNull();
	}

}
