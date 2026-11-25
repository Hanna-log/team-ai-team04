package dev.teamai.digest.web;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.digest.DigestService;
import dev.teamai.digest.DigestSettingView;
import dev.teamai.team.TeamService;

@RestController
class DigestController {

	private final DigestService digests;

	private final TeamService teams;

	DigestController(DigestService digests, TeamService teams) {
		this.digests = digests;
		this.teams = teams;
	}

	record SaveRequest(String webhookUrl, Integer sendHour, Boolean enabled) {
	}

	@GetMapping("/api/teams/{teamId}/digest")
	DigestSettingView get(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return digests.setting(teams.resolve(auth), teamId);
	}

	@PatchMapping("/api/teams/{teamId}/digest")
	DigestSettingView save(@PathVariable UUID teamId, @RequestBody SaveRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return digests.save(teams.resolve(auth), teamId, request.webhookUrl(), request.sendHour(),
				request.enabled() == null || request.enabled());
	}

	@PostMapping("/api/teams/{teamId}/digest/test")
	Map<String, Integer> test(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return Map.of("messages", digests.sendNow(teams.resolve(auth), teamId));
	}

}
