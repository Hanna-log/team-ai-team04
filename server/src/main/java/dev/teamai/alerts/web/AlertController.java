package dev.teamai.alerts.web;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.alerts.AlertService;
import dev.teamai.alerts.AlertSettingView;
import dev.teamai.team.TeamService;

/** 실시간 알림 설정(팀 키 전용): 종류별 켜기/끄기와 시험 보내기. */
@RestController
class AlertController {

	private final AlertService alerts;

	private final TeamService teams;

	AlertController(AlertService alerts, TeamService teams) {
		this.alerts = alerts;
		this.teams = teams;
	}

	record SaveRequest(Boolean overlap, Boolean rules, Boolean check, Boolean mention) {
	}

	@GetMapping("/api/teams/{teamId}/alerts")
	AlertSettingView get(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return alerts.setting(teams.resolve(auth), teamId);
	}

	@PatchMapping("/api/teams/{teamId}/alerts")
	AlertSettingView save(@PathVariable UUID teamId, @RequestBody SaveRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return alerts.save(teams.resolve(auth), teamId, request.overlap(), request.rules(), request.check(),
				request.mention());
	}

	@PostMapping("/api/teams/{teamId}/alerts/test")
	Map<String, Boolean> test(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		alerts.sendTest(teams.resolve(auth), teamId);
		return Map.of("sent", true);
	}

}
