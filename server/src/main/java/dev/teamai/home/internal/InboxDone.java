package dev.teamai.home.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 팀원이 홈 화면 '나에게 온 것' 한 줄을 처리한 표시. */
@Entity
@Table(name = "home_inbox_done")
public class InboxDone {

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(name = "member_id", nullable = false)
	private UUID memberId;

	@Column(name = "item_key", nullable = false)
	private String itemKey;

	@Column(name = "done_at", nullable = false)
	private Instant doneAt;

	protected InboxDone() {
	}

	public InboxDone(UUID teamId, UUID memberId, String itemKey, Instant doneAt) {
		this.id = UUID.randomUUID();
		this.teamId = teamId;
		this.memberId = memberId;
		this.itemKey = itemKey;
		this.doneAt = doneAt;
	}

	public String getItemKey() {
		return itemKey;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public Instant getDoneAt() {
		return doneAt;
	}

}
