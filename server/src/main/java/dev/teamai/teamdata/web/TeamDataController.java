package dev.teamai.teamdata.web;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.team.TeamService;
import dev.teamai.teamdata.TeamDataService;

/** 팀 데이터 내보내기(팀 키 전용, ops/01). */
@RestController
class TeamDataController {

	private final TeamService teams;

	private final TeamDataService data;

	TeamDataController(TeamService teams, TeamDataService data) {
		this.teams = teams;
		this.data = data;
	}

	@GetMapping("/api/teams/{teamId}/export")
	ResponseEntity<byte[]> export(@PathVariable UUID teamId,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		byte[] zip = data.export(teams.resolve(auth), teamId);
		String name = "teamai-export-" + LocalDate.now(ZoneId.of("Asia/Seoul")) + ".zip";
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.contentType(MediaType.parseMediaType("application/zip"))
			.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
			.body(zip);
	}

}
