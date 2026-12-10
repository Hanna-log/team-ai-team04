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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.board.BoardService;
import dev.teamai.board.CardStatus;
import dev.teamai.board.CardThread;
import dev.teamai.board.CardThreadService;
import dev.teamai.board.CardView;
import dev.teamai.board.WorkingNowView;
import dev.teamai.team.TeamService;

@RestController
class BoardController {

	private final BoardService board;

	private final TeamService teams;

	private final CardThreadService threads;

	private final dev.teamai.board.ReviewService reviews;

	BoardController(BoardService board, TeamService teams, CardThreadService threads,
			dev.teamai.board.ReviewService reviews) {
		this.reviews = reviews;
		this.board = board;
		this.teams = teams;
		this.threads = threads;
	}

	record CreateCardRequest(@NotBlank @Size(max = 200) String title, @Size(max = 4000) String description,
			UUID assigneeId, LocalDate dueDate, List<String> fileScope) {
	}

	record EditCardRequest(@NotBlank @Size(max = 200) String title, @Size(max = 4000) String description) {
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

	/** 카드 하나. 개인 키로 읽으면 다음 AI 세션에 넣을 최근 댓글({@code recentComments})이 붙는다(훅이 세션 시작 때 읽는다). */
	@GetMapping("/api/cards/{cardId}")
	CardView get(@PathVariable UUID cardId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return threads.cardWithContext(teams.resolve(auth), cardId);
	}

	record CommentRequest(@NotNull @Size(max = 4000) String body) {
	}

	/** 카드 대화: 자동 항목과 댓글을 시간순으로. 같은 팀의 팀 키와 개인 키 모두 읽는다. */
	@GetMapping("/api/cards/{cardId}/thread")
	CardThread thread(@PathVariable UUID cardId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return threads.thread(teams.resolve(auth), cardId);
	}

	/** 댓글 쓰기. 개인 키만 쓴다. */
	@PostMapping("/api/cards/{cardId}/comments")
	@ResponseStatus(HttpStatus.CREATED)
	CardThread.Comment comment(@PathVariable UUID cardId, @Valid @RequestBody CommentRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return threads.write(teams.resolve(auth), cardId, request.body());
	}

	/** 카드 지우기. 팀 키나 그 팀 팀원의 개인 키. 세션은 남기고 카드 연결만 푼다. */
	@DeleteMapping("/api/cards/{cardId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void deleteCard(@PathVariable UUID cardId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		board.delete(teams.resolve(auth), cardId);
	}

	/** 댓글 고치기. 쓴 사람의 개인 키만. */
	@PatchMapping("/api/comments/{commentId}")
	CardThread.Comment editComment(@PathVariable UUID commentId, @Valid @RequestBody CommentRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return threads.edit(teams.resolve(auth), commentId, request.body());
	}

	/** 댓글 지우기. 쓴 사람의 개인 키만. */
	@DeleteMapping("/api/comments/{commentId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void deleteComment(@PathVariable UUID commentId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		threads.delete(teams.resolve(auth), commentId);
	}

	/** 세션 종료 훅이 경고를 띄우려고 읽는다. 세션 주인의 개인 키만 쓸 수 있다. */
	@GetMapping("/v1/sessions/{sessionId}/overlaps")
	List<CardView.Overlap> overlaps(@PathVariable String sessionId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.overlapsForSession(teams.resolve(auth), sessionId);
	}

	/** 팀의 '지금 작업 중' 목록. 팀 키와 같은 팀 개인 키 모두 읽는다. {@code path}를 주면 그 파일을 건드리는 작업을 함께 준다. */
	@GetMapping("/api/teams/{teamId}/working-now")
	WorkingNowView workingNow(@PathVariable UUID teamId,
			@org.springframework.web.bind.annotation.RequestParam(required = false) String path,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.workingNow(teams.resolve(auth), teamId, path);
	}

	/** 작업 전 겹침 경고용 목록. 훅이 세션 시작·프롬프트 때 받아 두고 고치기 전에는 서버에 묻지 않는다. 개인 키만 쓸 수 있다. */
	@GetMapping("/v1/overlap-watch")
	List<CardView.WatchCard> overlapWatch(
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.overlapWatch(teams.resolve(auth));
	}

	/**
	 * PR 코멘트용 Markdown. GitHub Action이 브랜치 이름의 카드 번호로 부른다. 연동 키(권장)나 팀 키만 쓸 수 있고 키의 팀 카드만 찾는다.
	 */
	@GetMapping(value = "/v1/cards/{number}/pr-summary", produces = "text/markdown;charset=UTF-8")
	String prSummary(@PathVariable int number,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		var caller = teams.resolveIntegration(auth);
		return board.prSummary(caller, caller.teamId(), number);
	}

	/**
	 * 브랜치 이름으로 찾은 카드의 PR 코멘트용 Markdown. 브랜치에 {@code card-<번호>}가 없을 때 GitHub Action이 부른다. 연동 키나 팀 키만 쓸 수
	 * 있고 키의 팀 카드만 찾는다. 맞는 카드가 없으면 404.
	 */
	@GetMapping(value = "/v1/pr-summary", produces = "text/markdown;charset=UTF-8")
	String prSummaryOfBranch(@RequestParam @Size(max = 200) String branch,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.prSummaryOfBranch(teams.resolveIntegration(auth), branch);
	}

	/**
	 * PR 리뷰 받기(연동 키 전용). GitHub Action이 리뷰 제출·줄 의견 작성 때 보낸다. 브랜치에 맞는 카드가 없으면 저장하지 않고 200
	 * ({@code ignored: true}).
	 */
	@PostMapping("/v1/reviews")
	dev.teamai.board.ReviewService.Result review(@RequestBody dev.teamai.board.ReviewService.IncomingReview request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return reviews.receive(teams.resolveIntegration(auth), request);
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

	/** 카드 제목·설명 고치기(만든 본인 또는 팀 키). */
	@PatchMapping("/api/cards/{cardId}")
	CardView edit(@PathVariable UUID cardId, @Valid @RequestBody EditCardRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return board.edit(teams.resolve(auth), cardId, request.title(), request.description());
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
