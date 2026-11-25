package dev.teamai.session;

import java.util.UUID;

/**
 * SessionStart 이벤트에 작업 카드 ID가 실려 왔을 때 발행된다. board 모듈이 같은 팀 카드인지 확인해 연결한다.
 */
public record SessionCardLinkRequested(UUID sessionPk, UUID teamId, UUID cardId) {
}
