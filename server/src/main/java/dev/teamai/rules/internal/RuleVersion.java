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

	protected RuleVersion() {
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

}
