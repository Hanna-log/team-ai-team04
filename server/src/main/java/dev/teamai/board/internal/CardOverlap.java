package dev.teamai.board.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 세션 하나의 바뀐 파일이 다른 팀원의 진행 중 카드 하나와 겹친 기록. 파일은 줄바꿈으로 구분한다. */
@Entity
@Table(name = "card_overlap")
public class CardOverlap {

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(name = "source_session_pk", nullable = false)
	private UUID sourceSessionPk;

	@Column(name = "source_member_id", nullable = false)
	private UUID sourceMemberId;

	@Column(name = "source_card_id")
	private UUID sourceCardId;

	/** 상대가 카드 없는 직접 작업이면 {@code null}. */
	@Column(name = "target_card_id")
	private UUID targetCardId;

	@Column(name = "target_member_id", nullable = false)
	private UUID targetMemberId;

	/** 상대가 AI 세션·카드가 아니라 팀원의 직접 작업(로컬 git 훅 스냅숏)이면 true. */
	@Column(name = "target_human_work", nullable = false)
	private boolean targetHumanWork;

	@Column(nullable = false)
	private String files;

	@Column(name = "detected_at", nullable = false)
	private Instant detectedAt;

	protected CardOverlap() {
	}

	public CardOverlap(UUID teamId, UUID sourceSessionPk, UUID sourceMemberId, UUID sourceCardId, UUID targetCardId,
			UUID targetMemberId, String files, Instant detectedAt) {
		this.id = UUID.randomUUID();
		this.teamId = teamId;
		this.sourceSessionPk = sourceSessionPk;
		this.sourceMemberId = sourceMemberId;
		this.sourceCardId = sourceCardId;
		this.targetCardId = targetCardId;
		this.targetMemberId = targetMemberId;
		this.files = files;
		this.detectedAt = detectedAt;
	}

	/** 세션의 바뀐 파일이 다른 팀원의 직접 작업 파일과 겹친 기록. 상대 카드는 없다. */
	public static CardOverlap withHumanWork(UUID teamId, UUID sourceSessionPk, UUID sourceMemberId, UUID sourceCardId,
			UUID targetMemberId, String files, Instant detectedAt) {
		CardOverlap o = new CardOverlap(teamId, sourceSessionPk, sourceMemberId, sourceCardId, null, targetMemberId,
				files, detectedAt);
		o.targetHumanWork = true;
		return o;
	}

	public boolean isTargetHumanWork() {
		return targetHumanWork;
	}

	/** 겹침 기록을 다시 맞출 때 쓰는 상대 열쇠: 카드 ID 또는 직접 작업한 팀원. */
	public String targetKey() {
		return targetHumanWork ? "human:" + targetMemberId : "card:" + targetCardId;
	}

	public void refresh(UUID sourceCardId, String files, Instant detectedAt) {
		this.sourceCardId = sourceCardId;
		this.files = files;
		this.detectedAt = detectedAt;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public UUID getSourceSessionPk() {
		return sourceSessionPk;
	}

	public UUID getSourceMemberId() {
		return sourceMemberId;
	}

	public UUID getSourceCardId() {
		return sourceCardId;
	}

	public UUID getTargetCardId() {
		return targetCardId;
	}

	public UUID getTargetMemberId() {
		return targetMemberId;
	}

	public String getFiles() {
		return files;
	}

	public Instant getDetectedAt() {
		return detectedAt;
	}

}
