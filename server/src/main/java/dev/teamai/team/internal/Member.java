package dev.teamai.team.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "member")
public class Member {

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(nullable = false)
	private String name;

	@Column(nullable = false)
	private String agent;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected Member() {
	}

	public Member(UUID teamId, String name, String agent, Instant createdAt) {
		this.id = UUID.randomUUID();
		this.teamId = teamId;
		this.name = name;
		this.agent = agent;
		this.createdAt = createdAt;
	}

	public UUID getId() {
		return id;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public String getName() {
		return name;
	}

	public String getAgent() {
		return agent;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

}
