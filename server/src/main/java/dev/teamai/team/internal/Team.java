package dev.teamai.team.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "team")
public class Team {

	@Id
	private UUID id;

	@Column(nullable = false)
	private String name;

	@Column(name = "team_key_hash", nullable = false)
	private String teamKeyHash;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected Team() {
	}

	public Team(String name, String teamKeyHash, Instant createdAt) {
		this.id = UUID.randomUUID();
		this.name = name;
		this.teamKeyHash = teamKeyHash;
		this.createdAt = createdAt;
	}

	public UUID getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public String getTeamKeyHash() {
		return teamKeyHash;
	}

	public void changeTeamKeyHash(String teamKeyHash) {
		this.teamKeyHash = teamKeyHash;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

}
