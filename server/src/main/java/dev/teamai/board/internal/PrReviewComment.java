package dev.teamai.board.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** PR 리뷰의 줄 단위 의견. GitHub 의견 id로 팀마다 한 번만 저장한다. */
@Entity
@Table(name = "pr_review_comment")
public class PrReviewComment {

	@Id
	private UUID id;

	@Column(name = "review_id", nullable = false)
	private UUID reviewId;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(name = "card_id", nullable = false)
	private UUID cardId;

	@Column(name = "github_comment_id", nullable = false)
	private long githubCommentId;

	@Column(name = "author_login", nullable = false)
	private String authorLogin;

	@Column(nullable = false)
	private boolean bot;

	private String path;

	private Integer line;

	@Column(nullable = false)
	private String body;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected PrReviewComment() {
	}

	public PrReviewComment(UUID reviewId, UUID teamId, UUID cardId, long githubCommentId, String authorLogin,
			boolean bot, String path, Integer line, String body, Instant createdAt) {
		this.id = UUID.randomUUID();
		this.reviewId = reviewId;
		this.teamId = teamId;
		this.cardId = cardId;
		this.githubCommentId = githubCommentId;
		this.authorLogin = authorLogin;
		this.bot = bot;
		this.path = path;
		this.line = line;
		this.body = body;
		this.createdAt = createdAt;
	}

	public UUID getReviewId() {
		return reviewId;
	}

	public String getAuthorLogin() {
		return authorLogin;
	}

	public boolean isBot() {
		return bot;
	}

	public String getPath() {
		return path;
	}

	public Integer getLine() {
		return line;
	}

	public String getBody() {
		return body;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

}
