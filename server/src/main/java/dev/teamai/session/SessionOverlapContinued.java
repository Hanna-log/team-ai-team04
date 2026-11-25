package dev.teamai.session;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 팀원이 작업 전 겹침 경고를 보고 계속하기를 고른 뒤 파일을 고쳤을 때 발행된다. board 모듈이 카드 활동 기록으로 남긴다.
 * @param cardId 세션이 연결된 내 작업 카드. 연결되지 않았으면 {@code null}.
 * @param filePath 고친 파일(저장소 상대 경로).
 * @param withCardIds 경고에 나온 상대 카드.
 */
public record SessionOverlapContinued(UUID sessionPk, UUID teamId, UUID memberId, UUID cardId, String filePath,
		List<UUID> withCardIds, Instant occurredAt) {
}
