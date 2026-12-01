package dev.teamai.board.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 카드 활동 기록 하나: 작업 전 겹침 경고 뒤 계속하기({@link #OVERLAP_CONTINUED})와 담당자 변경({@link #ASSIGNEE_CHANGED}). */
@Entity
@Table(name = "card_activity")
public class CardActivity {

	public static final String OVERLAP_CONTINUED = "OVERLAP_CONTINUED";

	public static final String ASSIGNEE_CHANGED = "ASSIGNEE_CHANGED";

	public static final String STATUS_CHANGED = "STATUS_CHANGED";

	@Column(name = "from_status")
	private String fromStatus;

	@Column(name = "to_status")
	private String toStatus;

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(name = "card_id", nullable = false)
	private UUID cardId;

	@Column(nullable = false)
	private String kind;

	@Column(name = "member_id")
	private UUID memberId;

	@Column(name = "with_card_id")
	private UUID withCardId;

	@Column(name = "with_member_id")
	private UUID withMemberId;

	@Column(name = "file_path")
	private String filePath;

	@Column(name = "from_member_id")
	private UUID fromMemberId;

	@Column(name = "to_member_id")
	private UUID toMemberId;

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

	/** 담당자 변경 기록. {@code memberId}는 바꾼 팀원이며 팀 키로 바꿨으면 {@code null}이다. */
	public static CardActivity assigneeChanged(UUID teamId, UUID cardId, UUID memberId, UUID fromMemberId,
			UUID toMemberId, Instant occurredAt) {
		CardActivity a = new CardActivity(teamId, cardId, ASSIGNEE_CHANGED, memberId, null, null, null, occurredAt);
		a.fromMemberId = fromMemberId;
		a.toMemberId = toMemberId;
		return a;
	}

	/** 카드 상태 이동 기록. {@code memberId}는 옮긴 팀원이며 팀 키로 옮겼으면 {@code null}이다. */
	public static CardActivity statusChanged(UUID teamId, UUID cardId, UUID memberId, String fromStatus,
			String toStatus, Instant occurredAt) {
		CardActivity a = new CardActivity(teamId, cardId, STATUS_CHANGED, memberId, null, null, null, occurredAt);
		a.fromStatus = fromStatus;
		a.toStatus = toStatus;
		return a;
	}

	public String getFromStatus() {
		return fromStatus;
	}

	public String getToStatus() {
		return toStatus;
	}

	public UUID getFromMemberId() {
		return fromMemberId;
	}

	public UUID getToMemberId() {
		return toMemberId;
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
