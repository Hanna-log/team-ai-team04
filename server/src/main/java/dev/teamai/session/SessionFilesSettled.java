package dev.teamai.session;

import java.util.List;
import java.util.UUID;

/**
 * Stop·SessionEnd에서 git 기준 바뀐 파일 목록이 정해졌을 때 발행된다. board 모듈이 이를 받아 겹침을 계산한다.
 * @param cardId 세션이 연결된 작업 카드. 연결되지 않았으면 {@code null}.
 * @param changedFiles 저장소 상대 경로. 비어 있을 수 있다.
 */
public record SessionFilesSettled(UUID sessionPk, UUID teamId, UUID memberId, String sessionId, UUID cardId,
		List<String> changedFiles) {
}
