package dev.teamai.board.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** GitHub PR 리뷰 하나. GitHub 리뷰 id로 팀마다 한 번만 저장한다. */
@Entity
@Table(name = "pr_review")
public class PrReview {

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(name = "card_id", nullable = false)
	private UUID cardId;

	@Column(name = "github_review_id", nullable = false)
	private long githubReviewId;

	@Column(name = "pr_number", nullable = false)
	private int prNumber;

	@Column(name = "pr_url")
	private String prUrl;

	@Column(name = "author_login", nullable = false)
	private String authorLogin;

	@Column(nullable = false)
	private boolean bot;

	@Column(nullable = false)
	private String state;

	private String body;

	@Column(name = "submitted_at", nullable = false)
	private Instant submittedAt;

	@Column(name = "received_at", nullable = false)
	private Instant receivedAt;

	protected PrReview() {
	}

	public PrReview(UUID teamId, UUID cardId, long githubReviewId, int prNumber, String prUrl, String authorLogin,
			boolean bot, String state, String body, Instant submittedAt, Instant receivedAt) {
		this.id = UUID.randomUUID();
		this.teamId = teamId;
		this.cardId = cardId;
		this.githubReviewId = githubReviewId;
		this.prNumber = prNumber;
		this.prUrl = prUrl;
		this.authorLogin = authorLogin;
		this.bot = bot;
		this.state = state;
		this.body = body;
		this.submittedAt = submittedAt;
		this.receivedAt = receivedAt;
	}

	public UUID getId() {
		return id;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public UUID getCardId() {
		return cardId;
	}

	public long getGithubReviewId() {
		return githubReviewId;
	}

	public int getPrNumber() {
		return prNumber;
	}

	public String getPrUrl() {
		return prUrl;
	}

	public String getAuthorLogin() {
		return authorLogin;
	}

	public boolean isBot() {
		return bot;
	}

	public String getState() {
		return state;
	}

	public String getBody() {
		return body;
	}

	public Instant getSubmittedAt() {
		return submittedAt;
	}

	public Instant getReceivedAt() {
		return receivedAt;
	}

}
