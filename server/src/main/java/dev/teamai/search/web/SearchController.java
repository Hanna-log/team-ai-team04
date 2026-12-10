package dev.teamai.search.web;

import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.search.SearchQuery;
import dev.teamai.search.SearchService;
import dev.teamai.search.SearchView;
import dev.teamai.team.TeamService;

@RestController
class SearchController {

	private final SearchService search;

	private final TeamService teams;

	SearchController(SearchService search, TeamService teams) {
		this.search = search;
		this.teams = teams;
	}

	/**
	 * 기록 검색. 같은 팀의 팀 키와 개인 키가 읽는다.
	 *
	 * @param q 검색어(공백으로 나눈 낱말이 모두 들어간 기록)
	 * @param file 파일 경로(부분 일치, 또는 {@code src/auth/**} 모양)
	 * @param member 팀원 아이디(나간 팀원 포함)
	 * @param kind 종류(쉼표로 여러 개): session, commit, prompt, card, comment, review, handoff
	 * @param from 이 날짜부터(YYYY-MM-DD, 한국 시간)
	 * @param to 이 날짜까지(포함)
	 * @param cursor 앞 쪽 응답의 {@code nextCursor}
	 */
	@GetMapping("/api/teams/{teamId}/search")
	SearchView search(@PathVariable UUID teamId, @RequestParam(required = false) String q,
			@RequestParam(required = false) String file, @RequestParam(required = false) UUID member,
			@RequestParam(required = false) String kind, @RequestParam(required = false) String from,
			@RequestParam(required = false) String to, @RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
		return search.search(teams.resolve(auth), teamId,
				SearchQuery.parse(q, file, member, kind, from, to, cursor, limit));
	}

}
