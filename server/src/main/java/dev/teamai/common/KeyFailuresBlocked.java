package dev.teamai.common;

import java.time.Instant;

/**
 * 같은 IP에서 틀린 키(웹 로그인 포함)가 짧은 시간에 여러 번 와서 {@code until}까지 막았다. 팀을 모르므로 받는 쪽(team의 감사 기록)이
 * 그 IP에서 로그인한 팀을 찾아 남긴다. 키 값은 담지 않는다.
 */
public record KeyFailuresBlocked(String ip, Instant until) {
}
