package dev.teamai.common.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import dev.teamai.common.KeyFailuresBlocked;

/**
 * 요청 수 상한(키별·IP별, 분 단위 고정 창)과 틀린 키 막기(같은 IP에서 짧은 시간에 401이 여러 번 나면 잠시 막기).
 * 서버 한 대 기준 메모리 계수기다. 키는 해시로만 들고, 기록에는 키 값을 남기지 않는다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class RequestLimitFilter extends OncePerRequestFilter {

	private static final Logger log = LoggerFactory.getLogger(RequestLimitFilter.class);

	private static final long WINDOW_SECONDS = 60;

	private final int perKey;

	private final int perIp;

	private final int badKeyLimit;

	private final long badKeyBlockSeconds;

	private final ObjectProvider<Clock> clock;

	private final Map<String, Window> keyWindows = new ConcurrentHashMap<>();

	private final Map<String, Window> ipWindows = new ConcurrentHashMap<>();

	private final Map<String, Window> badKeyWindows = new ConcurrentHashMap<>();

	private final Map<String, Instant> blockedUntil = new ConcurrentHashMap<>();

	private volatile long lastPurge;

	private final ApplicationEventPublisher events;

	RequestLimitFilter(@Value("${teamai.rate-limit.per-key-per-minute:600}") int perKey,
			@Value("${teamai.rate-limit.per-ip-per-minute:3000}") int perIp,
			@Value("${teamai.rate-limit.bad-key-per-minute:10}") int badKeyLimit,
			@Value("${teamai.rate-limit.bad-key-block-minutes:10}") long badKeyBlockMinutes, ObjectProvider<Clock> clock,
			ApplicationEventPublisher events) {
		this.events = events;
		this.perKey = perKey;
		this.perIp = perIp;
		this.badKeyLimit = badKeyLimit;
		this.badKeyBlockSeconds = badKeyBlockMinutes * 60;
		this.clock = clock;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = request.getRequestURI();
		return !(path.startsWith("/api/") || path.startsWith("/v1/"));
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Instant now = clock.getIfAvailable(Clock::systemUTC).instant();
		long nowSec = now.getEpochSecond();
		purge(nowSec);
		String ip = request.getRemoteAddr();

		Instant until = blockedUntil.get(ip);
		if (until != null) {
			if (now.isBefore(until)) {
				reject(response, Math.max(1, until.getEpochSecond() - nowSec), "틀린 키가 여러 번 와서 잠시 막았어요.");
				return;
			}
			blockedUntil.remove(ip, until);
		}

		long ipRetry = count(ipWindows, ip, perIp, nowSec);
		if (ipRetry > 0) {
			reject(response, ipRetry, "요청이 너무 많아요. 잠시 뒤 다시 보내 주세요.");
			return;
		}
		String auth = request.getHeader(HttpHeaders.AUTHORIZATION);
		boolean hasKey = auth != null && !auth.isBlank();
		if (hasKey) {
			long keyRetry = count(keyWindows, hash(auth.strip()), perKey, nowSec);
			if (keyRetry > 0) {
				reject(response, keyRetry, "요청이 너무 많아요. 잠시 뒤 다시 보내 주세요.");
				return;
			}
		}

		// 웹 로그인(POST /api/session)은 키를 본문으로 받으므로 틀린 키 막기에 함께 센다.
		boolean login = "POST".equals(request.getMethod()) && ("/api/session".equals(request.getRequestURI())
				|| "/api/team-restore".equals(request.getRequestURI()));

		chain.doFilter(request, response);
		if ((hasKey || login) && response.getStatus() == HttpServletResponse.SC_UNAUTHORIZED) {
			long over = count(badKeyWindows, ip, badKeyLimit - 1, nowSec);
			if (over > 0) {
				Instant blockEnd = now.plusSeconds(badKeyBlockSeconds);
				blockedUntil.put(ip, blockEnd);
				badKeyWindows.remove(ip);
				log.warn("틀린 키 막기: ip={} failures>={} until={}", ip, badKeyLimit, blockEnd);
				try {
					events.publishEvent(new KeyFailuresBlocked(ip, blockEnd));
				}
				catch (RuntimeException e) {
					// 감사 기록을 못 남겨도 막기는 그대로 둔다.
					log.warn("틀린 키 막기 감사 기록 실패: {}", e.toString());
				}
			}
		}
	}

	/** 창 안의 횟수를 하나 올리고, 상한을 넘었으면 창이 끝날 때까지 남은 초를, 아니면 0을 돌려준다. */
	private static long count(Map<String, Window> windows, String id, int limit, long nowSec) {
		long start = nowSec - nowSec % WINDOW_SECONDS;
		Window w = windows.compute(id, (k, old) -> old == null || old.start != start ? new Window(start, 1)
				: new Window(start, old.count + 1));
		if (w.count > limit) {
			return Math.max(1, start + WINDOW_SECONDS - nowSec);
		}
		return 0;
	}

	private void purge(long nowSec) {
		if (nowSec - lastPurge < WINDOW_SECONDS) {
			return;
		}
		lastPurge = nowSec;
		long current = nowSec - nowSec % WINDOW_SECONDS;
		keyWindows.values().removeIf(w -> w.start < current);
		ipWindows.values().removeIf(w -> w.start < current);
		badKeyWindows.values().removeIf(w -> w.start < current);
		blockedUntil.values().removeIf(u -> u.getEpochSecond() <= nowSec);
	}

	private static void reject(HttpServletResponse response, long retryAfter, String message) throws IOException {
		response.setStatus(429);
		response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
		response.setContentType("application/json;charset=UTF-8");
		response.getOutputStream()
			.write(("{\"status\":429,\"error\":\"" + message + "\"}").getBytes(StandardCharsets.UTF_8));
	}

	private static String hash(String value) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private record Window(long start, int count) {
	}

}
