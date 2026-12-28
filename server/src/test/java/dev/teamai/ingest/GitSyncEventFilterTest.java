package dev.teamai.ingest;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GitSyncEventFilterTest {

	@Test
	void ignoresPostMergeAndPostCheckoutGitHookSnapshotsWithoutCommit() {
		AgentEventRecorded postMerge = humanWork("git", "git-human-work", null);
		assertThat(postMerge.isNonEditingGitSync()).isTrue();
	}

	@Test
	void ignoresMergeCommitsInKoreanAndEnglishConventions() {
		for (String msg : List.of(
				"merge : develop 최신 내용 반영 [#101]",
				"merge(dm) : develop 최신 내용 반영",
				"merge: sync develop",
				"Merge branch 'develop' into feat/user-37",
				"Merge remote-tracking branch 'origin/develop' into feat/dm-101",
				"Merge pull request #193 from org/feat/dm-100",
				"Merge develop into feat/notification-108")) {
			AgentEventRecorded e = humanWork("git", "git-human-work",
					new AgentEventRecorded.Commit("bee3930", msg, "feat/dm-101", List.of("src/a.java")));
			assertThat(e.isNonEditingGitSync()).as("message=%s", msg).isTrue();
		}
	}

	@Test
	void keepsNormalDirectCommitsIdeEditingAndAiSessions() {
		AgentEventRecorded normalCommit = humanWork("git", "git-human-work",
				new AgentEventRecorded.Commit("492e920", "feat(dm) : 대화방 목록 구현 [#101]", "feat/dm-101",
						List.of("src/dm/Conv.java")));
		AgentEventRecorded ideEdit = humanWork("intellij", "ide-editing", null);
		AgentEventRecorded aiStop = new AgentEventRecorded(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
				"s-1", AgentEventRecorded.STOP, "claude-code", Instant.now(), null, null, null, null,
				List.of("src/dm/Conv.java"), null);

		assertThat(normalCommit.isNonEditingGitSync()).isFalse();
		assertThat(ideEdit.isNonEditingGitSync()).isFalse();
		assertThat(aiStop.isNonEditingGitSync()).isFalse();
	}

	private static AgentEventRecorded humanWork(String agent, String sessionId, AgentEventRecorded.Commit commit) {
		return new AgentEventRecorded(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), sessionId,
				AgentEventRecorded.HUMAN_WORK, agent, Instant.now(), null, null, null, null,
				List.of("src/a.java"), null, List.of(), null, commit);
	}

}
