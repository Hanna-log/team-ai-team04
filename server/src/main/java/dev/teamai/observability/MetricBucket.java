package dev.teamai.observability;

import java.util.Arrays;

import dev.teamai.common.ApiException;

/** v1의 앱 전체 30초 구간. 마지막 지연 버킷은 5000ms 초과를 뜻한다. */
public record MetricBucket(long startSecond, int requests, int errors, int[] latencyCounts) {

	public static final int WINDOW_SECONDS = 30;

	private static final int MAX_REQUESTS = 10_000_000;

	private static final int[] UPPER_MILLIS = { 5, 10, 25, 50, 100, 250, 1000, 5000 };

	public MetricBucket {
		if (startSecond % WINDOW_SECONDS != 0 || requests < 0 || requests > MAX_REQUESTS
				|| errors < 0 || errors > requests || latencyCounts == null
				|| latencyCounts.length != UPPER_MILLIS.length + 1
				|| Arrays.stream(latencyCounts).anyMatch(count -> count < 0 || count > MAX_REQUESTS)
				|| Arrays.stream(latencyCounts).asLongStream().sum() != requests) {
			throw ApiException.badRequest("30초 구간의 요청 수, 5xx 수 또는 지연 버킷을 확인해 주세요.");
		}
	}

	public Point point() {
		if (requests == 0) {
			return new Point(startSecond, requests, errors, null, false);
		}
		int rank = (requests * 95 + 99) / 100;
		int cumulative = 0;
		for (int i = 0; i < UPPER_MILLIS.length; i++) {
			cumulative += latencyCounts[i];
			if (cumulative >= rank) {
				return new Point(startSecond, requests, errors, UPPER_MILLIS[i], false);
			}
		}
		return new Point(startSecond, requests, errors, null, true);
	}

	public record Point(long startSecond, int requests, int errors, Integer p95Millis, boolean p95Overflow) {
	}

}
