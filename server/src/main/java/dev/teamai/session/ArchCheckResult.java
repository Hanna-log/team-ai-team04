package dev.teamai.session;

import java.time.Instant;

/**
 * 세션의 마지막 아키텍처 검사 결과.
 * @param result {@code passed}(통과), {@code failed}(실패), {@code timeout}(시간 초과).
 * @param summary 어긴 규칙과 파일의 짧은 요약(가려져 있음). 없으면 {@code null}.
 * @param durationMs 검사에 걸린 시간(밀리초).
 */
public record ArchCheckResult(String result, String summary, long durationMs, Instant checkedAt) {
}
