package dev.teamai.alerts.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 팀의 알림 종류별 켜기/끄기. 행이 없으면 모두 켜짐. */
@Entity
@Table(name = "alert_setting")
public class AlertSetting {

	@Id
	@Column(name = "team_id")
	private UUID teamId;

	@Column(name = "overlap_enabled", nullable = false)
	private boolean overlapEnabled;

	@Column(name = "rules_enabled", nullable = false)
	private boolean rulesEnabled;

	@Column(name = "check_enabled", nullable = false)
	private boolean checkEnabled;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected AlertSetting() {
	}

	public AlertSetting(UUID teamId, Instant now) {
		this.teamId = teamId;
		this.overlapEnabled = true;
		this.rulesEnabled = true;
		this.checkEnabled = true;
		this.updatedAt = now;
	}

	public void update(Boolean overlap, Boolean rules, Boolean check, Instant now) {
		if (overlap != null) {
			overlapEnabled = overlap;
		}
		if (rules != null) {
			rulesEnabled = rules;
		}
		if (check != null) {
			checkEnabled = check;
		}
		updatedAt = now;
	}

	public boolean isOverlapEnabled() {
		return overlapEnabled;
	}

	public boolean isRulesEnabled() {
		return rulesEnabled;
	}

	public boolean isCheckEnabled() {
		return checkEnabled;
	}

}
