package dev.teamai.team.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 웹 화면 로그인 세션. 토큰 원문은 저장하지 않는다(ADR 0013). */
@Entity
@Table(name = "web_session")
public class WebSession {

	@Id
	private UUID id;

	@Column(name = "token_hash", nullable = false)
	private String tokenHash;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(name = "member_id")
	private UUID memberId;

	@Column(name = "member_key_id")
	private UUID memberKeyId;

	@Column(name = "team_key_hash")
	private String teamKeyHash;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "last_used_at", nullable = false)
	private Instant lastUsedAt;

	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

	/** 로그인한 곳의 IP 앞부분(틀린 키 잠금을 이 팀 감사 기록에 남길 때만 쓴다). */
	@Column(name = "ip_prefix")
	private String ipPrefix;

	protected WebSession() {
	}

	public void markIpPrefix(String ipPrefix) {
		this.ipPrefix = ipPrefix;
	}

	public WebSession(String tokenHash, UUID teamId, UUID memberId, UUID memberKeyId, String teamKeyHash, Instant now,
			Instant expiresAt) {
		this.id = UUID.randomUUID();
		this.tokenHash = tokenHash;
		this.teamId = teamId;
		this.memberId = memberId;
		this.memberKeyId = memberKeyId;
		this.teamKeyHash = teamKeyHash;
		this.createdAt = now;
		this.lastUsedAt = now;
		this.expiresAt = expiresAt;
	}

	public void touch(Instant now) {
		this.lastUsedAt = now;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public UUID getMemberId() {
		return memberId;
	}

	public UUID getMemberKeyId() {
		return memberKeyId;
	}

	public String getTeamKeyHash() {
		return teamKeyHash;
	}

	public Instant getLastUsedAt() {
		return lastUsedAt;
	}

	public Instant getExpiresAt() {
		return expiresAt;
	}

}
