package dev.teamai.session;

import java.util.List;
import java.util.UUID;

/**
 * 직접 작업 커밋이 기록 행으로 남은 뒤 발행된다. board가 받아 브랜치 이름의 카드 번호, 없으면 그 팀원의 진행 중 카드 파일 범위로
 * 카드를 찾아 {@link SessionService#linkCard}로 잇는다.
 */
public record HumanCommitRecorded(UUID sessionPk, UUID teamId, UUID memberId, String branch, List<String> files) {
}
