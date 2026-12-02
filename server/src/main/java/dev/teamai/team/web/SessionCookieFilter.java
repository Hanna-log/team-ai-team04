package dev.teamai.team.web;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 웹 세션 쿠키를 {@code Authorization: Bearer <세션 토큰>}으로 옮겨 기존 인증·요청 수 제한을 그대로 쓰게 한다(ADR 0013).
 * Bearer 헤더가 있으면 그것이 먼저다. 쿠키로 들어온 상태 변경 요청은 {@code Origin}이 우리 주소일 때만 받는다(CSRF 막기).
 * 요청 수 제한 필터보다 먼저 돈다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
class SessionCookieFilter extends OncePerRequestFilter {

	static final String COOKIE = "__Host-teamai_session";

	private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

	private final Set<String> allowedOrigins;

	SessionCookieFilter(
			@Value("${teamai.cors.allowed-origins:http://localhost:5173,http://127.0.0.1:5173}") String origins) {
		this.allowedOrigins = Set.copyOf(Arrays.stream(origins.split(","))
			.map(String::strip)
			.filter(s -> !s.isEmpty())
			.toList());
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = request.getRequestURI();
		return !(path.startsWith("/api/") || path.startsWith("/v1/"));
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		boolean unsafe = !SAFE_METHODS.contains(request.getMethod());
		// 로그인 자체도 다른 사이트에서 부르지 못하게 한다(Origin이 있으면 확인).
		boolean keyInBody = "/api/session".equals(request.getRequestURI())
				|| "/api/team-restore".equals(request.getRequestURI());
		if (unsafe && keyInBody && request.getHeader(HttpHeaders.ORIGIN) != null
				&& !sameOrigin(request)) {
			forbid(response);
			return;
		}
		String auth = request.getHeader(HttpHeaders.AUTHORIZATION);
		String token = auth == null || auth.isBlank() ? cookie(request) : null;
		if (token == null) {
			chain.doFilter(request, response);
			return;
		}
		if (unsafe && !sameOrigin(request)) {
			forbid(response);
			return;
		}
		chain.doFilter(new BearerRequest(request, "Bearer " + token), response);
	}

	static String cookie(HttpServletRequest request) {
		Cookie[] cookies = request.getCookies();
		if (cookies == null) {
			return null;
		}
		for (Cookie c : cookies) {
			if (COOKIE.equals(c.getName()) && c.getValue() != null && !c.getValue().isBlank()) {
				return c.getValue();
			}
		}
		return null;
	}

	private boolean sameOrigin(HttpServletRequest request) {
		String origin = request.getHeader(HttpHeaders.ORIGIN);
		if (origin == null || origin.isBlank() || "null".equals(origin)) {
			return false;
		}
		if (allowedOrigins.contains(origin.strip())) {
			return true;
		}
		String host = request.getHeader(HttpHeaders.HOST);
		try {
			String authority = URI.create(origin.strip()).getRawAuthority();
			return host != null && authority != null && authority.equalsIgnoreCase(host.strip());
		}
		catch (IllegalArgumentException e) {
			return false;
		}
	}

	private static void forbid(HttpServletResponse response) throws IOException {
		response.setStatus(HttpServletResponse.SC_FORBIDDEN);
		response.setContentType("application/json;charset=UTF-8");
		response.getOutputStream()
			.write("{\"status\":403,\"error\":\"다른 주소에서 온 요청이라 막았어요.\"}".getBytes(StandardCharsets.UTF_8));
	}

	/** 쿠키의 세션 토큰을 Authorization 헤더로 보이게 한다. */
	private static final class BearerRequest extends HttpServletRequestWrapper {

		private final String authorization;

		BearerRequest(HttpServletRequest request, String authorization) {
			super(request);
			this.authorization = authorization;
		}

		@Override
		public String getHeader(String name) {
			return HttpHeaders.AUTHORIZATION.equalsIgnoreCase(name) ? authorization : super.getHeader(name);
		}

		@Override
		public Enumeration<String> getHeaders(String name) {
			return HttpHeaders.AUTHORIZATION.equalsIgnoreCase(name) ? Collections.enumeration(List.of(authorization))
					: super.getHeaders(name);
		}

		@Override
		public Enumeration<String> getHeaderNames() {
			List<String> names = Collections.list(super.getHeaderNames());
			if (names.stream().noneMatch(HttpHeaders.AUTHORIZATION::equalsIgnoreCase)) {
				names.add(HttpHeaders.AUTHORIZATION);
			}
			return Collections.enumeration(names);
		}

	}

}
