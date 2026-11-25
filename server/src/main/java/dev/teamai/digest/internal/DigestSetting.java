package dev.teamai.digest.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "digest_setting")
public class DigestSetting {

	@Id
	@Column(name = "team_id")
	private UUID teamId;

	@Column(name = "webhook_url", nullable = false)
	private String webhookUrl;

	@Column(name = "send_hour", nullable = false)
	private int sendHour;

	@Column(nullable = false)
	private boolean enabled;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected DigestSetting() {
	}

	public DigestSetting(UUID teamId, String webhookUrl, int sendHour, boolean enabled, Instant updatedAt) {
		this.teamId = teamId;
		update(webhookUrl, sendHour, enabled, updatedAt);
	}

	public void update(String webhookUrl, int sendHour, boolean enabled, Instant updatedAt) {
		if (webhookUrl != null) {
			this.webhookUrl = webhookUrl;
		}
		this.sendHour = sendHour;
		this.enabled = enabled;
		this.updatedAt = updatedAt;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public String getWebhookUrl() {
		return webhookUrl;
	}

	public int getSendHour() {
		return sendHour;
	}

	public boolean isEnabled() {
		return enabled;
	}

}
