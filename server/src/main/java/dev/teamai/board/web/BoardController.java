package dev.teamai.board.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.board.BoardService;
import dev.teamai.board.CardStatus;
import dev.teamai.board.CardView;
import dev.teamai.board.WorkingNowView;
import dev.teamai.team.TeamService;

@RestController
class BoardController {

	private final BoardService board;

	private final TeamService teams;

	BoardController(BoardService board, TeamService teams) {
		this.board = board;
		this.teams = teams;
	}

	record CreateCardRequest(@NotBlank @Size(max = 200) String title, @Size(max = 4000) String description,
			UUID assigneeId, LocalDate dueDate, List<String> fileScope) {
	}

	record AssignCardRequest(UUID assigneeId) {
	}

	record MoveCardRequest(@NotNull CardStatus status) {
	}

	@GetMapping("/api/teams/{teamId}/cards")
	List<CardView> list(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.list(teams.resolve(auth), teamId);
	}

	@GetMapping("/api/cards/{cardId}")
	CardView get(@PathVariable UUID cardId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.get(teams.resolve(auth), cardId);
	}

	/** 세션 종료 훅이 경고를 띄우려고 읽는다. 세션 주인의 기록 키만 쓸 수 있다. */
	@GetMapping("/v1/sessions/{sessionId}/overlaps")
	List<CardView.Overlap> overlaps(@PathVariable String sessionId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.overlapsForSession(teams.resolve(auth), sessionId);
	}

	/** 팀의 '지금 작업 중' 목록. 팀 키와 같은 팀 기록 키 모두 읽는다. {@code path}를 주면 그 파일을 건드리는 작업을 함께 준다. */
	@GetMapping("/api/teams/{teamId}/working-now")
	WorkingNowView workingNow(@PathVariable UUID teamId,
			@org.springframework.web.bind.annotation.RequestParam(required = false) String path,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.workingNow(teams.resolve(auth), teamId, path);
	}

	/** 작업 전 겹침 경고용 목록. 훅이 세션 시작·프롬프트 때 받아 두고 고치기 전에는 서버에 묻지 않는다. 기록 키만 쓸 수 있다. */
	@GetMapping("/v1/overlap-watch")
	List<CardView.WatchCard> overlapWatch(
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.overlapWatch(teams.resolve(auth));
	}

	/** PR 코멘트용 Markdown. GitHub Action이 브랜치 이름의 카드 번호로 부른다. 팀 키만 쓸 수 있고 키의 팀 카드만 찾는다. */
	@GetMapping(value = "/v1/cards/{number}/pr-summary", produces = "text/markdown;charset=UTF-8")
	String prSummary(@PathVariable int number,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		var caller = teams.resolve(auth);
		return board.prSummary(caller, caller.teamId(), number);
	}

	/** 팀을 밝혀 부르는 같은 Markdown. 다른 팀의 키면 403. */
	@GetMapping(value = "/api/teams/{teamId}/cards/by-number/{number}/pr-summary",
			produces = "text/markdown;charset=UTF-8")
	String prSummaryOfTeam(@PathVariable UUID teamId, @PathVariable int number,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.prSummary(teams.resolve(auth), teamId, number);
	}

	@PostMapping("/api/teams/{teamId}/cards")
	@ResponseStatus(HttpStatus.CREATED)
	CardView create(@PathVariable UUID teamId, @Valid @RequestBody CreateCardRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.create(teams.resolve(auth), teamId, new BoardService.NewCard(request.title(),
				request.description(), request.assigneeId(), request.dueDate(), request.fileScope()));
	}

	@PatchMapping("/api/cards/{cardId}/assignee")
	CardView assign(@PathVariable UUID cardId, @RequestBody AssignCardRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.reassign(teams.resolve(auth), cardId, request.assigneeId());
	}

	@PatchMapping("/api/cards/{cardId}/status")
	CardView move(@PathVariable UUID cardId, @Valid @RequestBody MoveCardRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.move(teams.resolve(auth), cardId, request.status());
	}

}
