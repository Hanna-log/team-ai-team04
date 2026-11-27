package dev.teamai.board;

import java.time.Instant;
import java.util.List;

/** GitHub에서 마지막으로 읽은 이슈 정보. */
public record GitHubIssue(long repositoryId, long id, int number, String title, String state,
		List<String> assignees, String url, Instant updatedAt) {

	public boolean isOpen() {
		return "open".equals(state);
	}

	public boolean sameIssue(GitHubIssue other) {
		return repositoryId == other.repositoryId && id == other.id && number == other.number;
	}

	CardStatus cardStatus() {
		return isOpen() ? CardStatus.TODO : CardStatus.DONE;
	}

}
