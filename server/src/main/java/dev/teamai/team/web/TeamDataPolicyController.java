package dev.teamai.team.web;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.common.ApiException;
import dev.teamai.team.AuditLog;
import dev.teamai.team.TeamInfo;
import dev.teamai.team.TeamService;

/** 감사 기록 보기, 원문 보존 기간, 팀 삭제 예정·되살리기(ops/01). 팀 데이터 내보내기는 teamdata 모듈에 있다. */
@RestController
class TeamDataPolicyController {

	private final TeamService teams;

	private final AuditLog audit;

	TeamDataPolicyController(TeamService teams, AuditLog audit) {
		this.teams = teams;
		this.audit = audit;
	}

	/** 감사 기록(팀 키 전용), 최근 순. {@code action}으로 종류를 거른다. */
	@GetMapping("/api/teams/{teamId}/audit")
	ResponseEntity<List<AuditLog.Entry>> audit(@PathVariable UUID teamId,
			@RequestParam(required = false) String action, @RequestParam(defaultValue = "200") int limit,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		AuditLog.Action filter = null;
		var caller = teams.resolve(auth);
		if (action != null && !action.isBlank()) {
			try {
				filter = AuditLog.Action.valueOf(action.strip().toUpperCase(Locale.ROOT));
			}
			catch (IllegalArgumentException e) {
				caller.requireTeamKey(teamId);
				throw ApiException.badRequest("모르는 감사 기록 종류예요: " + action.strip());
			}
		}
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(audit.list(caller, teamId, filter, limit));
	}

	@GetMapping("/api/teams/{teamId}/data-policy")
	TeamInfo.DataPolicy policy(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return teams.dataPolicy(teams.resolve(auth), teamId);
	}

	/** {@code promptRetentionDays}: 30·90·180 또는 {@code null}(무기한). */
	record RetentionRequest(Integer promptRetentionDays) {
	}

	@PutMapping("/api/teams/{teamId}/data-policy")
	TeamInfo.DataPolicy changePolicy(@PathVariable UUID teamId, @RequestBody RetentionRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return teams.changePromptRetention(teams.resolve(auth), teamId, request.promptRetentionDays());
	}

	record DeleteRequest(@NotBlank @Size(max = 100) String confirmName) {
	}

	/** 팀 삭제 예정(팀 키 전용, 팀 이름 확인). 모든 키가 바로 막히고 30일 뒤 실제로 지운다. */
	@PostMapping("/api/teams/{teamId}/deletion")
	TeamInfo.DataPolicy scheduleDeletion(@PathVariable UUID teamId, @Valid @RequestBody DeleteRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return teams.scheduleDeletion(teams.resolve(auth), teamId, request.confirmName());
	}

	record RestoreRequest(@NotBlank @Size(max = 200) String key) {
	}

	/** 삭제 예정 팀 되살리기: 막힌 팀 키를 본문으로 한 번 받는다(웹 로그인처럼, 틀린 키 막기에 함께 센다). */
	@PostMapping("/api/team-restore")
	ResponseEntity<TeamInfo> restore(@Valid @RequestBody RestoreRequest request) {
		return ResponseEntity.status(HttpStatus.OK).body(teams.restore(request.key()));
	}

}
