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

	/** 디스코드 알림에서 @로 부를 사용자 아이디(숫자). 없으면 이름만 쓴다. */
	@Column(name = "discord_user_id")
	private String discordUserId;

	/** 내보낸 때. 없으면 지금 팀원이다. */
	@Column(name = "removed_at")
	private Instant removedAt;

	protected Member() {
	}

	public Instant getRemovedAt() {
		return removedAt;
	}

	/** 내보낸다: 디스코드 아이디를 지우고 나간 때를 남긴다. 이미 나갔으면 그대로 둔다. */
	public void remove(Instant now) {
		if (removedAt == null) {
			removedAt = now;
		}
		discordUserId = null;
	}

	public String getDiscordUserId() {
		return discordUserId;
	}

	public void changeDiscordUserId(String discordUserId) {
		this.discordUserId = discordUserId;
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
