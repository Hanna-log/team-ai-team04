package dev.teamai.board.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 카드 활동 기록 하나. 지금은 작업 전 겹침 경고 뒤 계속하기({@link #OVERLAP_CONTINUED})만 남긴다. */
@Entity
@Table(name = "card_activity")
public class CardActivity {

	public static final String OVERLAP_CONTINUED = "OVERLAP_CONTINUED";

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(name = "card_id", nullable = false)
	private UUID cardId;

	@Column(nullable = false)
	private String kind;

	@Column(name = "member_id", nullable = false)
	private UUID memberId;

	@Column(name = "with_card_id")
	private UUID withCardId;

	@Column(name = "with_member_id")
	private UUID withMemberId;

	@Column(name = "file_path", nullable = false)
	private String filePath;

	@Column(name = "occurred_at", nullable = false)
	private Instant occurredAt;

	protected CardActivity() {
	}

	public CardActivity(UUID teamId, UUID cardId, String kind, UUID memberId, UUID withCardId, UUID withMemberId,
			String filePath, Instant occurredAt) {
		this.id = UUID.randomUUID();
		this.teamId = teamId;
		this.cardId = cardId;
		this.kind = kind;
		this.memberId = memberId;
		this.withCardId = withCardId;
		this.withMemberId = withMemberId;
		this.filePath = filePath;
		this.occurredAt = occurredAt;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public UUID getCardId() {
		return cardId;
	}

	public String getKind() {
		return kind;
	}

	public UUID getMemberId() {
		return memberId;
	}

	public UUID getWithCardId() {
		return withCardId;
	}

	public UUID getWithMemberId() {
		return withMemberId;
	}

	public String getFilePath() {
		return filePath;
	}

	public Instant getOccurredAt() {
		return occurredAt;
	}

}
