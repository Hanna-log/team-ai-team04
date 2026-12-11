package dev.teamai.ingest.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.common.ApiException;
import dev.teamai.ingest.EventService;
import dev.teamai.ingest.EventView;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.team.Caller;
import dev.teamai.team.TeamService;

@RestController
class EventController {

	private static final int MAX_BATCH = 500;

	private final TeamService teams;

	private final EventService events;

	EventController(TeamService teams, EventService events) {
		this.teams = teams;
		this.events = events;
	}

	/** 훅이 이벤트 하나를 보낸다. 형식이 틀리면 400. */
	@PostMapping("/v1/events")
	ResponseEntity<EventService.Result> receive(@RequestBody IncomingEvent event,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		Caller member = teams.resolveMember(auth);
		EventService.Result result = events.ingest(member, java.util.Collections.singletonList(event));
		if (result.rejected() > 0) {
			throw ApiException.badRequest("이벤트 형식이 올바르지 않습니다.");
		}
		return ResponseEntity.accepted().body(result);
	}

	/** outbox에 쌓였던 이벤트를 한 번에 다시 보낸다. 형식이 틀린 항목은 건너뛴다. */
	@PostMapping("/v1/events/batch")
	ResponseEntity<EventService.Result> receiveBatch(@RequestBody List<IncomingEvent> batch,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		Caller member = teams.resolveMember(auth);
		if (batch.size() > MAX_BATCH) {
			throw ApiException.badRequest("한 번에 " + MAX_BATCH + "개까지 보낼 수 있습니다.");
		}
		return ResponseEntity.accepted().body(events.ingest(member, batch));
	}

	/** 시작하기·기록 연결 확인의 팀원별 수신 상태. 지금 팀원만(나간 팀원은 팀·키 관리의 접힌 목록에만, ui/02). */
	@GetMapping("/api/teams/{teamId}/record-status")
	List<EventService.RecordStatus> recordStatus(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		Caller caller = teams.resolve(auth).requireTeam(teamId);
		return events.recordStatus(caller, teams.activeMembers(teamId), teams.activityUnitMinutes(teamId));
	}

	/** 기록 연결 확인: 내 키로 보낸 최근 이벤트. */
	@GetMapping("/v1/events/recent")
	List<EventView> recent(@RequestParam(defaultValue = "30") int limit,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		Caller member = teams.resolveMember(auth);
		return events.recentForMember(member.memberId(), limit);
	}

}
