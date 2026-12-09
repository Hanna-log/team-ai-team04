package dev.teamai.board.internal;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import dev.teamai.board.GitHubIssues;

/**
 * 브랜치 이름으로 같은 팀 카드를 찾는다. {@code card-<번호>}가 있으면 그 카드, 없으면 팀에 설정된 브랜치 정규식으로 읽은 GitHub 이슈
 * 번호의 카드. 둘 다 없으면 빈 값.
 */
@Component
public class BranchCardFinder {

	static final Pattern CARD_BRANCH = Pattern.compile("(?:^|/)card-(\\d{1,9})(?:-|$)");

	private final WorkCardRepository cards;

	private final GitHubIssues github;

	BranchCardFinder(WorkCardRepository cards, GitHubIssues github) {
		this.cards = cards;
		this.github = github;
	}

	public static Integer cardNumber(String branch) {
		if (branch == null) {
			return null;
		}
		Matcher m = CARD_BRANCH.matcher(branch.strip());
		return m.find() ? Integer.valueOf(m.group(1)) : null;
	}

	public Optional<WorkCard> find(UUID teamId, String branch) {
		if (branch == null || branch.isBlank()) {
			return Optional.empty();
		}
		String b = branch.strip();
		Integer number = cardNumber(b);
		if (number != null) {
			return cards.findByTeamIdAndNumber(teamId, number);
		}
		return github.issueOfBranch(teamId, b)
			.flatMap(issue -> cards.findByTeamIdAndGithubIssueRepositoryIdAndGithubIssueNumber(teamId,
					issue.repositoryId(), issue.number()));
	}

}
