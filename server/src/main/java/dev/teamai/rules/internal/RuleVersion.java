package dev.teamai.rules.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 공용 규칙 파일 하나의 버전 하나. */
@Entity
@Table(name = "rule_version")
public class RuleVersion {

	public static final String BASELINE = "BASELINE";

	public static final String PENDING = "PENDING";

	/** 다른 팀원이 승인해 그 파일의 새 기준이 된 버전. */
	public static final String APPROVED = "APPROVED";

	/** 더 새 버전이 승인되어 정리된 옛 승인 대기 버전. */
	public static final String SUPERSEDED = "SUPERSEDED";

	@Column(name = "approved_by_member_id")
	private UUID approvedByMemberId;

	@Column(name = "approved_by_name")
	private String approvedByName;

	@Column(name = "approved_at")
	private Instant approvedAt;

	/** 숨은 지시 의심을 보고 문제없다고 표시한 팀원. */
	@Column(name = "checked_by_member_id")
	private UUID checkedByMemberId;

	@Column(name = "checked_by_name")
	private String checkedByName;

	@Column(name = "checked_at")
	private Instant checkedAt;

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(nullable = false)
	private String path;

	@Column(name = "version_no", nullable = false)
	private int versionNo;

	@Column(name = "content_hash", nullable = false)
	private String contentHash;

	@Column(nullable = false)
	private String content;

	@Column(nullable = false)
	private boolean truncated;

	@Column(nullable = false)
	private String status;

	@Column(name = "member_id")
	private UUID memberId;

	@Column(name = "member_name")
	private String memberName;

	@Column(name = "occurred_at", nullable = false)
	private Instant occurredAt;

	@Column(name = "received_at", nullable = false)
	private Instant receivedAt;

	@Column
	private String findings;

	protected RuleVersion() {
	}

	/** 저장 때 찾은 숨은 지시 의심(없으면 null). */
	public String getFindings() {
		return findings;
	}

	public RuleVersion(UUID teamId, String path, int versionNo, String contentHash, String content, boolean truncated,
			String status, UUID memberId, String memberName, Instant occurredAt, Instant receivedAt) {
		this.id = UUID.randomUUID();
		this.teamId = teamId;
		this.path = path;
		this.versionNo = versionNo;
		this.contentHash = contentHash;
		this.content = content;
		this.truncated = truncated;
		this.status = status;
		this.memberId = memberId;
		this.memberName = memberName;
		this.occurredAt = occurredAt;
		this.receivedAt = receivedAt;
	}

	public UUID getId() {
		return id;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public String getPath() {
		return path;
	}

	public int getVersionNo() {
		return versionNo;
	}

	public String getContentHash() {
		return contentHash;
	}

	public String getContent() {
		return content;
	}

	public boolean isTruncated() {
		return truncated;
	}

	public String getStatus() {
		return status;
	}

	public UUID getMemberId() {
		return memberId;
	}

	public String getMemberName() {
		return memberName;
	}

	public Instant getOccurredAt() {
		return occurredAt;
	}

	public Instant getReceivedAt() {
		return receivedAt;
	}

	public UUID getApprovedByMemberId() {
		return approvedByMemberId;
	}

	public String getApprovedByName() {
		return approvedByName;
	}

	public Instant getApprovedAt() {
		return approvedAt;
	}

	public void approve(UUID memberId, String memberName, Instant at) {
		this.status = APPROVED;
		this.approvedByMemberId = memberId;
		this.approvedByName = memberName;
		this.approvedAt = at;
		// 승인 화면에서 숨은 지시 의심도 같이 보므로, 승인하면 확인까지 한 것으로 본다.
		checkFindings(memberId, memberName, at);
	}

	public void checkFindings(UUID memberId, String memberName, Instant at) {
		this.checkedByMemberId = memberId;
		this.checkedByName = memberName;
		this.checkedAt = at;
	}

	public Instant getCheckedAt() {
		return checkedAt;
	}

	public void supersede() {
		this.status = SUPERSEDED;
	}

}
