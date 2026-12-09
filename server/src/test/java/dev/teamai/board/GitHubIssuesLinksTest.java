package dev.teamai.board;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GitHubIssuesLinksTest {

	private static final UUID A = UUID.fromString("11111111-1111-4111-8111-111111111111");
	private static final UUID B = UUID.fromString("22222222-2222-4222-8222-222222222222");

	@Test
	void legacySettingsAndTeamListAreMerged() {
		var links = GitHubIssues.links(A, 1, "a/app", "secret-a", B + ",b/app,2,secret-b,^x/(\\d+)-");
		assertThat(links).containsOnlyKeys(A, B);
		assertThat(links.get(A).branch()).isNull();
		assertThat(links.get(B).repository()).isEqualTo("b/app");
		assertThat(links.get(B).branch().pattern()).isEqualTo("^x/(\\d+)-");
	}

	@Test
	void entriesAreSplitBySemicolonOrNewlineAndBlankLinesAreSkipped() {
		assertThat(GitHubIssues.links(null, 0, "", "", A + ",a/app,1,t;\n\n" + B + ",b/app,2,t")).containsOnlyKeys(A, B);
		assertThat(GitHubIssues.links(null, 0, "", "", "")).isEmpty();
	}

	@Test
	void badEntriesStopStartupWithoutPrintingTheToken() {
		assertThatThrownBy(() -> GitHubIssues.links(null, 0, "", "", A + ",a/app,secret-token"))
			.isInstanceOf(IllegalStateException.class).hasMessageContaining("1번째").hasMessageNotContaining("secret");
		assertThatThrownBy(() -> GitHubIssues.links(null, 0, "", "", "not-a-uuid,a/app,1,secret-token"))
			.isInstanceOf(IllegalStateException.class).hasMessageNotContaining("secret");
		assertThatThrownBy(() -> GitHubIssues.links(null, 0, "", "", A + ",a/app,x,secret-token"))
			.isInstanceOf(IllegalStateException.class).hasMessageNotContaining("secret");
		assertThatThrownBy(() -> GitHubIssues.links(null, 0, "", "", A + ",a/app,1,secret-token,^feat/\\d+"))
			.isInstanceOf(IllegalStateException.class).hasMessageNotContaining("secret");
		assertThatThrownBy(() -> GitHubIssues.links(null, 0, "", "", A + ",a/app,1,secret-token,(["))
			.isInstanceOf(IllegalStateException.class).hasMessageNotContaining("secret");
		assertThatThrownBy(() -> GitHubIssues.links(A, 1, "a/app", "t", A + ",a/app,1,secret-token"))
			.isInstanceOf(IllegalStateException.class).hasMessageContaining("두 번");
	}

	@Test
	void issueNumberIsReadOnlyWithTheTeamPattern() {
		var github = new GitHubIssues(null, null, 0, "", "",
				A + ",a/app,10,t,^[a-z]+/(?:[a-z]+-)?(\\d{1,9})-;" + B + ",b/app,20,t");
		assertThat(github.issueOfBranch(A, "feat/user-165-login")).contains(new GitHubIssues.IssueRef(10, 165));
		assertThat(github.issueOfBranch(A, "chore/175-team-ai-setup")).contains(new GitHubIssues.IssueRef(10, 175));
		assertThat(github.issueOfBranch(A, "develop")).isEmpty();
		assertThat(github.issueOfBranch(A, "feat/user-0-x")).isEmpty();
		assertThat(github.issueOfBranch(B, "feat/user-165-login")).isEmpty();
		assertThat(github.issueOfBranch(UUID.randomUUID(), "feat/user-165-login")).isEmpty();
	}

}
