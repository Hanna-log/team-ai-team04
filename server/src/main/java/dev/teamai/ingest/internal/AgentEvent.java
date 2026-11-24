package dev.teamai.ingest.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import dev.teamai.ingest.EventView;

@Entity
@Table(name = "agent_event")
public class AgentEvent {

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(name = "member_id", nullable = false)
	private UUID memberId;

	@Column(name = "client_event_id", nullable = false)
	private String clientEventId;

	@Column(name = "session_id", nullable = false)
	private String sessionId;

	@Column(name = "event_type", nullable = false)
	private String eventType;

	@Column(nullable = false)
	private String agent;

	@Column(name = "occurred_at", nullable = false)
	private Instant occurredAt;

	@Column(name = "received_at", nullable = false)
	private Instant receivedAt;

	@Column(name = "tool_name")
	private String toolName;

	@Column(name = "file_path")
	private String filePath;

	@Column(name = "test_command")
	private String testCommand;

	@Column(name = "test_result")
	private String testResult;

	@Column(name = "detail")
	private String detail;

	@Column(name = "prompt")
	private String prompt;

	protected AgentEvent() {
	}

	public AgentEvent(UUID teamId, UUID memberId, String clientEventId, String sessionId, String eventType, String agent,
			Instant occurredAt, Instant receivedAt, String toolName, String filePath, String testCommand,
			String testResult, String detail, String prompt) {
		this.id = UUID.randomUUID();
		this.teamId = teamId;
		this.memberId = memberId;
		this.clientEventId = clientEventId;
		this.sessionId = sessionId;
		this.eventType = eventType;
		this.agent = agent;
		this.occurredAt = occurredAt;
		this.receivedAt = receivedAt;
		this.toolName = toolName;
		this.filePath = filePath;
		this.testCommand = testCommand;
		this.testResult = testResult;
		this.detail = detail;
		this.prompt = prompt;
	}

	public EventView toView() {
		return new EventView(id, memberId, sessionId, eventType, agent, occurredAt, receivedAt, toolName, filePath,
				testCommand, testResult, detail, prompt);
	}

	public UUID getId() {
		return id;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public UUID getMemberId() {
		return memberId;
	}

	public String getSessionId() {
		return sessionId;
	}

	public String getEventType() {
		return eventType;
	}

	public String getAgent() {
		return agent;
	}

	public Instant getOccurredAt() {
		return occurredAt;
	}

	public String getToolName() {
		return toolName;
	}

	public String getFilePath() {
		return filePath;
	}

	public String getTestCommand() {
		return testCommand;
	}

	public String getTestResult() {
		return testResult;
	}

}
