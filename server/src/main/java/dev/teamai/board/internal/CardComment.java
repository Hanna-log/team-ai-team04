package dev.teamai.board.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 카드 대화의 팀원 댓글 하나. 본문은 저장 전에 비밀을 가린 글자다. */
@Entity
@Table(name = "card_comment")
public class CardComment {

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(name = "card_id", nullable = false)
	private UUID cardId;

	@Column(name = "member_id", nullable = false)
	private UUID memberId;

	@Column(nullable = false)
	private String body;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "edited_at")
	private Instant editedAt;

	protected CardComment() {
	}

	public CardComment(UUID teamId, UUID cardId, UUID memberId, String body, Instant createdAt) {
		this.id = UUID.randomUUID();
		this.teamId = teamId;
		this.cardId = cardId;
		this.memberId = memberId;
		this.body = body;
		this.createdAt = createdAt;
	}

	public void edit(String body, Instant now) {
		this.body = body;
		this.editedAt = now;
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

	public UUID getMemberId() {
		return memberId;
	}

	public String getBody() {
		return body;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getEditedAt() {
		return editedAt;
	}

}
