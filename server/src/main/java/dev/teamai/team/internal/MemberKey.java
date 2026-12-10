package dev.teamai.team.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 개인 키. 키 평문은 저장하지 않고 SHA-256 해시와 앞 몇 글자(식별용)만 저장한다. */
@Entity
@Table(name = "member_key")
public class MemberKey {

	@Id
	private UUID id;

	@Column(name = "member_id", nullable = false)
	private UUID memberId;

	@Column(name = "key_hash", nullable = false)
	private String keyHash;

	@Column(name = "key_prefix", nullable = false)
	private String keyPrefix;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "revoked_at")
	private Instant revokedAt;

	protected MemberKey() {
	}

	public MemberKey(UUID memberId, String keyHash, String keyPrefix, Instant createdAt) {
		this.id = UUID.randomUUID();
		this.memberId = memberId;
		this.keyHash = keyHash;
		this.keyPrefix = keyPrefix;
		this.createdAt = createdAt;
	}

	public void revoke(Instant at) {
		if (revokedAt == null) {
			revokedAt = at;
		}
	}

	public UUID getId() {
		return id;
	}

	public UUID getMemberId() {
		return memberId;
	}

	public String getKeyPrefix() {
		return keyPrefix;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getRevokedAt() {
		return revokedAt;
	}

}
