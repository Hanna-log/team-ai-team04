package dev.teamai.session.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 팀원 한 명의 최신 사람 작업 스냅숏(AI 없이 직접 고친 파일). 파일은 줄바꿈으로 구분한다. */
@Entity
@Table(name = "human_work")
public class HumanWork {

	@Id
	@Column(name = "member_id")
	private UUID memberId;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(nullable = false)
	private String files;

	@Column(name = "recorded_at", nullable = false)
	private Instant recordedAt;

	protected HumanWork() {
	}

	public UUID getMemberId() {
		return memberId;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public String getFiles() {
		return files;
	}

	public Instant getRecordedAt() {
		return recordedAt;
	}

}
