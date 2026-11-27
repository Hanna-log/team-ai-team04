package dev.teamai.session.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "session_file")
public class SessionFile {

	@Id
	private UUID id;

	@Column(name = "session_pk", nullable = false)
	private UUID sessionPk;

	@Column(nullable = false)
	private String path;

	@Column(name = "change_count", nullable = false)
	private int changeCount;

	@Column(name = "last_changed_at", nullable = false)
	private Instant lastChangedAt;

	@Column(name = "last_changed_order", nullable = false, precision = 26, scale = 9)
	private BigDecimal lastChangedOrder;

	protected SessionFile() {
	}

	public UUID getSessionPk() {
		return sessionPk;
	}

	public String getPath() {
		return path;
	}

	public int getChangeCount() {
		return changeCount;
	}

	public Instant getLastChangedAt() {
		return lastChangedAt;
	}

}
