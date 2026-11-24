package dev.teamai.session.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "session_test_run")
public class SessionTestRun {

	@Id
	private UUID id;

	@Column(name = "session_pk", nullable = false)
	private UUID sessionPk;

	@Column(nullable = false)
	private String command;

	@Column(nullable = false)
	private String result;

	@Column(name = "occurred_at", nullable = false)
	private Instant occurredAt;

	protected SessionTestRun() {
	}

	public SessionTestRun(UUID sessionPk, String command, String result, Instant occurredAt) {
		this.id = UUID.randomUUID();
		this.sessionPk = sessionPk;
		this.command = command;
		this.result = result;
		this.occurredAt = occurredAt;
	}

	public UUID getSessionPk() {
		return sessionPk;
	}

	public String getCommand() {
		return command;
	}

	public String getResult() {
		return result;
	}

	public Instant getOccurredAt() {
		return occurredAt;
	}

}
