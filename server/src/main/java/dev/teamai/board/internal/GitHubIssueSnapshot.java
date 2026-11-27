package dev.teamai.board.internal;

import java.time.Instant;
import java.util.List;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import dev.teamai.board.GitHubIssue;

@Embeddable
public class GitHubIssueSnapshot {

	@Column(name = "github_repository_id")
	private Long repositoryId;

	@Column(name = "github_issue_id")
	private Long issueId;

	@Column(name = "github_issue_number")
	private Integer number;

	@Column(name = "github_issue_title")
	private String title;

	@Column(name = "github_issue_state")
	private String state;

	@Column(name = "github_issue_assignees")
	private String assignees;

	@Column(name = "github_issue_url")
	private String url;

	@Column(name = "github_issue_updated_at")
	private Instant updatedAt;

	protected GitHubIssueSnapshot() {
	}

	GitHubIssueSnapshot(GitHubIssue issue) {
		this.repositoryId = issue.repositoryId();
		this.issueId = issue.id();
		this.number = issue.number();
		this.title = issue.title();
		this.state = issue.state();
		this.assignees = String.join("\n", issue.assignees());
		this.url = issue.url();
		this.updatedAt = issue.updatedAt();
	}

	GitHubIssue view() {
		return new GitHubIssue(repositoryId, issueId, number, title, state,
				assignees.isEmpty() ? List.of() : List.of(assignees.split("\n")), url, updatedAt);
	}

}
