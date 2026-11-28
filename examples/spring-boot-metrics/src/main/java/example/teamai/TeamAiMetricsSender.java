package example.teamai;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

/** Optional sender for one synchronous Spring MVC application instance. */
public final class TeamAiMetricsSender extends OncePerRequestFilter {

	private static final int WINDOW_SECONDS = 30;
	private static final int MAX_PENDING = 4;
	private static final int MAX_REQUESTS = 10_000_000;
	private static final int[] UPPER_MILLIS = {5, 10, 25, 50, 100, 250, 1000, 5000};

	private final Clock clock;
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
	private final Deque<String> pending = new ArrayDeque<>();
	private Window active;

	public TeamAiMetricsSender(Clock clock) {
		this.clock = clock;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		long started = System.nanoTime();
		boolean failed = true;
		try {
			chain.doFilter(request, response);
			failed = false;
		}
		finally {
			if (!request.isAsyncStarted()) {
				int status = response.getStatus();
				record(failed || status >= 500 && status < 600, System.nanoTime() - started);
			}
		}
	}

	private synchronized void record(boolean failed, long elapsedNanos) {
		long currentStart = currentStart();
		closeCompleted(currentStart);
		if (active == null) {
			active = new Window(currentStart);
		}
		if (active.requests == MAX_REQUESTS) {
			return;
		}
		int bucket = 0;
		while (bucket < UPPER_MILLIS.length && elapsedNanos > TimeUnit.MILLISECONDS.toNanos(UPPER_MILLIS[bucket])) {
			bucket++;
		}
		active.counts[bucket]++;
		active.requests++;
		if (failed) {
			active.errors++;
		}
	}

	private long currentStart() {
		return Math.floorDiv(clock.instant().getEpochSecond(), WINDOW_SECONDS) * WINDOW_SECONDS;
	}

	private void closeCompleted(long currentStart) {
		if (active == null || active.start >= currentStart) {
			return;
		}
		if (pending.size() == MAX_PENDING) {
			pending.removeFirst();
		}
		pending.addLast(active.json());
		active = null;
	}

	/** A single scheduled caller retries the same serialized window after transport failure. */
	public void publish(URI endpoint, String key) throws IOException, InterruptedException {
		String payload;
		synchronized (this) {
			closeCompleted(currentStart());
			payload = pending.peekFirst();
		}
		if (payload == null) {
			return;
		}
		int status = http.send(HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(5))
				.header("Content-Type", "application/json")
				.header("Authorization", "Bearer " + key)
				.POST(HttpRequest.BodyPublishers.ofString(payload)).build(),
				HttpResponse.BodyHandlers.discarding()).statusCode();
		if (status == 204 || status == 400 || status == 409 || status == 413) {
			synchronized (this) {
				pending.removeFirstOccurrence(payload);
			}
		}
		if (status != 204) {
			throw new IOException("Team AI metrics upload returned HTTP " + status);
		}
	}

	private static final class Window {
		final long start;
		final int[] counts = new int[UPPER_MILLIS.length + 1];
		int requests;
		int errors;

		Window(long start) {
			this.start = start;
		}

		String json() {
			return """
					{"startSecond":%d,"requests":%d,"errors":%d,"latencyCounts":%s}
					""".formatted(start, requests, errors, Arrays.toString(counts));
		}
	}
}
