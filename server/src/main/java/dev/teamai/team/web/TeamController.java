package dev.teamai.team.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.team.AgentModelOptions;
import dev.teamai.team.AgentModels;
import dev.teamai.team.Caller;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;
import dev.teamai.team.TeamService;

@RestController
class TeamController {

	private final TeamService teams;

	TeamController(TeamService teams) {
		this.teams = teams;
	}

	record CreateTeamRequest(@NotBlank @Size(max = 100) String name) {
	}

	record AddMemberRequest(@NotBlank @Size(max = 50) String name, @NotBlank String agent) {
	}

	/**
	 * 키 하나로 내가 누구인지 확인한다. 웹 화면이 접속할 때 쓴다. {@code latestKitVersion}은 서버가 아는 최신 키트 버전으로,
	 * {@code setup.sh --check}가 이 저장소의 {@code .teamai/VERSION}과 견준다(ops/01).
	 */
	record Me(String kind, TeamInfo team, MemberInfo member, String latestKitVersion) {
	}

	@PostMapping("/api/teams")
	@ResponseStatus(HttpStatus.CREATED)
	TeamInfo.Created createTeam(@Valid @RequestBody CreateTeamRequest request) {
		return teams.createTeam(request.name());
	}

	@GetMapping("/api/me")
	Me me(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		Caller caller = teams.resolve(auth);
		TeamInfo team = teams.team(caller.teamId());
		MemberInfo member = caller.isMember() ? teams.members(caller.teamId())
			.stream()
			.filter(m -> m.id().equals(caller.memberId()))
			.findFirst()
			.orElse(null) : null;
		return new Me(caller.kind().name(), team, member, teams.latestKitVersion());
	}

	/**
	 * 팀원 목록. 기본은 나간 팀원까지(지난 기록의 이름과 '나간 팀원' 표시, 팀·키 관리의 접힌 목록용). {@code current=true}면 지금 팀원만 — 담당자·@부르기·거르기
	 * 후보처럼 지금 팀원을 고르는 곳에 쓴다(ui/02).
	 */
	@GetMapping("/api/teams/{teamId}/members")
	List<MemberInfo> members(@PathVariable UUID teamId, @RequestParam(defaultValue = "false") boolean current,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		Caller caller = teams.resolve(auth).requireTeam(teamId);
		// 디스코드 아이디는 팀 키와 본인에게만 보인다.
		return (current ? teams.activeMembers(teamId) : teams.members(teamId))
			.stream()
			.map(m -> caller.isMember() && !caller.isMember(m.id()) ? m.withoutDiscordId() : m)
			.toList();
	}

	record DiscordIdRequest(String discordUserId) {
	}

	/** 내 디스코드 아이디 넣기·지우기(개인 키 전용). */
	@org.springframework.web.bind.annotation.PutMapping("/api/me/discord")
	MemberInfo changeDiscordId(@RequestBody DiscordIdRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return teams.changeOwnDiscordId(teams.resolve(auth), request.discordUserId());
	}

	/**
	 * 내 AI별 작업 모델(개인 키 전용, 본인 것만). 훅이 세션 시작·끝에 받아 그 프로젝트 설정과 요약에 쓴다. 값이 {@code null}이면 내
	 * 기본값을 따른다.
	 */
	@GetMapping("/api/me/models")
	AgentModels models(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return teams.ownModels(teams.resolve(auth));
	}

	/** 내 설정 드롭다운의 AI별 모델·노력치 허용 목록(서버 고정 목록). 어느 키로든 읽을 수 있다. */
	@GetMapping("/api/agent-model-options")
	AgentModelOptions.Catalog modelOptions(
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		teams.resolve(auth);
		return AgentModelOptions.CATALOG;
	}

	/** 내 AI별 작업 모델 바꾸기(개인 키 전용). 비운 칸은 '내 기본값 따름'. */
	@org.springframework.web.bind.annotation.PutMapping("/api/me/models")
	AgentModels changeModels(@RequestBody AgentModels request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return teams.changeOwnModels(teams.resolve(auth), request);
	}

	@PostMapping("/api/teams/{teamId}/members")
	@ResponseStatus(HttpStatus.CREATED)
	MemberInfo addMember(@PathVariable UUID teamId, @Valid @RequestBody AddMemberRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return teams.addMember(teams.resolve(auth), teamId, request.name(), request.agent());
	}

	record ChangeAgentRequest(@NotBlank String agent) {
	}

	/** 팀원의 에이전트 바꾸기(팀 키 전용). {@code none}이면 AI 안 씀(직접 작업만). */
	@org.springframework.web.bind.annotation.PutMapping("/api/teams/{teamId}/members/{memberId}/agent")
	MemberInfo changeAgent(@PathVariable UUID teamId, @PathVariable UUID memberId,
			@Valid @RequestBody ChangeAgentRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return teams.changeAgent(teams.resolve(auth), teamId, memberId, request.agent());
	}

	/** 팀원 내보내기(팀 키 전용). 키와 웹 로그인은 바로 401, 기록은 '나간 팀원'으로 남는다. 다시 불러도 204. */
	@org.springframework.web.bind.annotation.DeleteMapping("/api/teams/{teamId}/members/{memberId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void removeMember(@PathVariable UUID teamId, @PathVariable UUID memberId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		teams.removeMember(teams.resolve(auth), teamId, memberId);
	}

	/** 팀 키 다시 발급(팀 키 전용). 옛 팀 키는 바로 401이 된다. */
	@PostMapping("/api/teams/{teamId}/team-key")
	@ResponseStatus(HttpStatus.CREATED)
	TeamInfo.Created reissueTeamKey(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return teams.reissueTeamKey(teams.resolve(auth), teamId);
	}

	/** 연동 키 상태(팀 키 전용, 원문 없음). */
	@GetMapping("/api/teams/{teamId}/integration-key")
	TeamInfo.IntegrationKey integrationKey(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return teams.integrationKey(teams.resolve(auth), teamId);
	}

	/** 연동 키 발급·재발급(팀 키 전용). 원문은 이 응답에서 한 번만 보인다. 옛 연동 키는 바로 401. */
	@PostMapping("/api/teams/{teamId}/integration-key")
	@ResponseStatus(HttpStatus.CREATED)
	TeamInfo.IntegrationKey issueIntegrationKey(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return teams.issueIntegrationKey(teams.resolve(auth), teamId);
	}

	/** 연동 키 폐기(팀 키 전용). */
	@org.springframework.web.bind.annotation.DeleteMapping("/api/teams/{teamId}/integration-key")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void revokeIntegrationKey(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		teams.revokeIntegrationKey(teams.resolve(auth), teamId);
	}

	@PostMapping("/api/teams/{teamId}/members/{memberId}/keys")
	@ResponseStatus(HttpStatus.CREATED)
	TeamInfo.IssuedKey issueKey(@PathVariable UUID teamId, @PathVariable UUID memberId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return teams.issueKey(teams.resolve(auth), teamId, memberId);
	}

	/** 발급 화면에서 키 파일을 받았다고 감사 기록에 남긴다(팀 키 전용, 파일은 브라우저에서 만든다). */
	@PostMapping("/api/teams/{teamId}/members/{memberId}/key-file-downloaded")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void keyFileDownloaded(@PathVariable UUID teamId, @PathVariable UUID memberId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		teams.keyFileDownloaded(teams.resolve(auth), teamId, memberId);
	}

}
