package dev.teamai.team.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 감사 기록 한 줄(ops/01). 키 값은 담지 않는다. */
@Entity
@Table(name = "audit_log")
public class AuditEntry {

	@Id
	private UUID id;

	/** 같은 때에 남은 줄의 순서(DB가 매긴다). */
	@Column(insertable = false, updatable = false)
	private Long seq;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(nullable = false)
	private Instant at;

	@Column(name = "actor_kind", nullable = false)
	private String actorKind;

	@Column(name = "actor_member_id")
	private UUID actorMemberId;

	@Column(name = "actor_name")
	private String actorName;

	@Column(nullable = false)
	private String action;

	private String target;

	private String detail;

	@Column(name = "ip_prefix")
	private String ipPrefix;

	protected AuditEntry() {
	}

	public AuditEntry(UUID teamId, Instant at, String actorKind, UUID actorMemberId, String actorName, String action,
			String target, String detail, String ipPrefix) {
		this.id = UUID.randomUUID();
		this.teamId = teamId;
		this.at = at;
		this.actorKind = actorKind;
		this.actorMemberId = actorMemberId;
		this.actorName = actorName;
		this.action = action;
		this.target = target;
		this.detail = detail;
		this.ipPrefix = ipPrefix;
	}

	public UUID getId() {
		return id;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public Instant getAt() {
		return at;
	}

	public String getActorKind() {
		return actorKind;
	}

	public UUID getActorMemberId() {
		return actorMemberId;
	}

	public String getActorName() {
		return actorName;
	}

	public String getAction() {
		return action;
	}

	public String getTarget() {
		return target;
	}

	public String getDetail() {
		return detail;
	}

	public String getIpPrefix() {
		return ipPrefix;
	}

}
