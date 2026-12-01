package dev.teamai.home.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.home.HomeService;
import dev.teamai.home.HomeView;
import dev.teamai.team.TeamService;

@RestController
class HomeController {

	private final HomeService home;

	private final TeamService teams;

	HomeController(HomeService home, TeamService teams) {
		this.home = home;
		this.teams = teams;
	}

	record DoneRequest(@NotBlank @Size(max = 120) String key) {
	}

	record ContinueRequest(@NotBlank @Size(max = 500) String path) {
	}

	/** 홈(오늘) 화면을 한 번에. 같은 팀의 팀 키와 기록 키 모두 읽는다. */
	@GetMapping("/api/teams/{teamId}/home")
	HomeView home(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return home.home(teams.resolve(auth), teamId);
	}

	/** '나에게 온 것' 한 줄을 처리함(기록 키만). */
	@PostMapping("/api/teams/{teamId}/home/done")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void done(@PathVariable UUID teamId, @Valid @RequestBody DoneRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		home.markDone(teams.resolve(auth), teamId, request.key());
	}

	/** '받기' 되돌리기(기록 키 본인만, 누른 뒤 잠깐). 시간이 지났으면 409. */
	@PostMapping("/api/teams/{teamId}/home/done/undo")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void undoDone(@PathVariable UUID teamId, @Valid @RequestBody DoneRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		home.undoDone(teams.resolve(auth), teamId, request.key());
	}

	/**
	 * 겹침 한 줄의 '알고 진행'(기록 키만). 카드 활동 기록에 '겹침 경고 뒤 계속 고침'을 남긴다. {@code undoIds}는 되돌리기에 그대로 보낸다.
	 */
	@PostMapping("/api/teams/{teamId}/home/overlaps/continue")
	Map<String, Object> continueOverlap(@PathVariable UUID teamId, @Valid @RequestBody ContinueRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		List<UUID> ids = home.continueOverlap(teams.resolve(auth), teamId, request.path());
		return Map.of("recorded", ids.size(), "undoIds", ids);
	}

	record UndoContinueRequest(@NotNull @Size(max = 50) List<UUID> undoIds) {
	}

	/** '알고 진행' 되돌리기(기록 키 본인만, 누른 뒤 잠깐). 시간이 지났으면 409. */
	@PostMapping("/api/teams/{teamId}/home/overlaps/continue/undo")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void undoContinueOverlap(@PathVariable UUID teamId, @Valid @RequestBody UndoContinueRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		home.undoContinueOverlap(teams.resolve(auth), teamId, request.undoIds());
	}

}
