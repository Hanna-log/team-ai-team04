package dev.teamai.rules.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.rules.RuleViews;
import dev.teamai.rules.RulesService;
import dev.teamai.team.TeamService;

@RestController
class RulesController {

	private final RulesService rules;

	private final TeamService teams;

	RulesController(RulesService rules, TeamService teams) {
		this.rules = rules;
		this.teams = teams;
	}

	@GetMapping("/api/teams/{teamId}/rules")
	RuleViews.Overview overview(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return rules.overview(teams.resolve(auth), teamId);
	}

	@GetMapping("/api/teams/{teamId}/rules/history")
	List<RuleViews.Version> history(@PathVariable UUID teamId, @RequestParam String path,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return rules.history(teams.resolve(auth), teamId, path);
	}

	@PostMapping("/api/teams/{teamId}/rules/versions/{versionId}/approve")
	RuleViews.Approval approve(@PathVariable UUID teamId, @PathVariable UUID versionId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return rules.approve(teams.resolve(auth), teamId, versionId);
	}

}
