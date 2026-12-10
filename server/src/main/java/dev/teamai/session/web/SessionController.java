package dev.teamai.session.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.session.SessionService;
import dev.teamai.session.SessionViews;
import dev.teamai.session.StructuredSummary;
import dev.teamai.team.TeamService;

@RestController
class SessionController {

	private final TeamService teams;

	private final SessionService sessions;

	SessionController(TeamService teams, SessionService sessions) {
		this.teams = teams;
		this.sessions = sessions;
	}

	/** {@code summary}(자유 문장)와 {@code structured}(정해진 칸) 중 하나 이상. 옛 훅은 {@code summary}만 보낸다. */
	record SummaryRequest(@Size(max = 20_000) String summary, StructuredSummary structured) {
	}

	@GetMapping("/api/teams/{teamId}/sessions")
	List<SessionViews.Item> list(@PathVariable UUID teamId, @RequestParam(required = false) UUID memberId,
			@RequestParam(defaultValue = "50") int limit,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return sessions.list(teams.resolve(auth), teamId, memberId, limit);
	}

	@GetMapping("/api/sessions/{id}")
	SessionViews.Detail detail(@PathVariable UUID id,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return sessions.detail(teams.resolve(auth), id);
	}

	/** 웹에서 내 세션 요약 고치기. 세션 주인의 개인 키만. */
	@PatchMapping("/api/sessions/{id}/summary")
	SessionViews.Item editSummary(@PathVariable UUID id, @Valid @RequestBody SummaryRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return sessions.editSummary(teams.resolve(auth), id, request.summary(), request.structured());
	}

	/** 요약 편집 이력(최근 것 먼저). */
	@GetMapping("/api/sessions/{id}/summary-edits")
	List<SessionViews.SummaryEdit> summaryEdits(@PathVariable UUID id,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return sessions.summaryEdits(teams.resolve(auth), id);
	}

	/** 훅이 이어 붙일 이전 요약을 읽는다. {sessionId}는 훅이 보낸 세션 ID(브랜치를 옮겼으면 {@code <ID>@<브랜치>}). */
	@GetMapping("/v1/sessions/{sessionId}/summary")
	SessionViews.Item currentSummary(@PathVariable String sessionId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return sessions.summaryOf(teams.resolveMember(auth), sessionId);
	}

	/** 훅이 백그라운드로 만든 세션 요약을 저장한다. {sessionId}는 Claude Code의 session_id. */
	@PostMapping("/v1/sessions/{sessionId}/summary")
	SessionViews.Item summary(@PathVariable String sessionId, @Valid @RequestBody SummaryRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return sessions.saveSummary(teams.resolveMember(auth), sessionId, request.summary(), request.structured());
	}

}
