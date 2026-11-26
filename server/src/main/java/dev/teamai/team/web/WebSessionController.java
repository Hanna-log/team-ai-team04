package dev.teamai.team.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import dev.teamai.team.TeamService;

/** 웹 화면 로그인·로그아웃(ADR 0013). 키는 본문으로 한 번 받고, 쿠키에는 키가 아닌 세션 토큰만 싣는다. */
@RestController
class WebSessionController {

	private final TeamService teams;

	WebSessionController(TeamService teams) {
		this.teams = teams;
	}

	record LoginRequest(@NotBlank @Size(max = 200) String key) {
	}

	@PostMapping("/api/session")
	ResponseEntity<Void> login(@Valid @RequestBody LoginRequest request) {
		String token = teams.login(request.key());
		return ResponseEntity.noContent()
			.header(HttpHeaders.SET_COOKIE, cookie(token, TeamService.SESSION_MAX_AGE.toSeconds()))
			.build();
	}

	@DeleteMapping("/api/session")
	ResponseEntity<Void> logout(HttpServletRequest request) {
		teams.logout(SessionCookieFilter.cookie(request));
		return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", 0)).build();
	}

	private static String cookie(String value, long maxAgeSeconds) {
		return ResponseCookie.from(SessionCookieFilter.COOKIE, value)
			.httpOnly(true)
			.secure(true)
			.sameSite("Strict")
			.path("/")
			.maxAge(maxAgeSeconds)
			.build()
			.toString();
	}

}
