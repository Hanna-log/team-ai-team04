package dev.teamai.session.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 팀원이 웹에서 세션 요약을 고친 기록 한 줄. 고치기 전·후는 {@code {summary, structured}} JSON 글. */
@Entity
@Table(name = "session_summary_edit")
public class SessionSummaryEdit {

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(name = "session_pk", nullable = false)
	private UUID sessionPk;

	@Column(name = "member_id", nullable = false)
	private UUID memberId;

	@Column(name = "edited_at", nullable = false)
	private Instant editedAt;

	@Column(name = "before_json")
	private String beforeJson;

	@Column(name = "after_json", nullable = false)
	private String afterJson;

	protected SessionSummaryEdit() {
	}

	public SessionSummaryEdit(UUID teamId, UUID sessionPk, UUID memberId, Instant editedAt, String beforeJson,
			String afterJson) {
		this.id = UUID.randomUUID();
		this.teamId = teamId;
		this.sessionPk = sessionPk;
		this.memberId = memberId;
		this.editedAt = editedAt;
		this.beforeJson = beforeJson;
		this.afterJson = afterJson;
	}

	public UUID getId() {
		return id;
	}

	public UUID getMemberId() {
		return memberId;
	}

	public Instant getEditedAt() {
		return editedAt;
	}

	public String getBeforeJson() {
		return beforeJson;
	}

	public String getAfterJson() {
		return afterJson;
	}

}
