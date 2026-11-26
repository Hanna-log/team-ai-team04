package dev.teamai.rules;

import java.util.UUID;

/** 공용 규칙 파일의 새 버전이 승인 대기로 저장됐다. 내용은 담지 않는다(파일 경로와 바꾼 사람만). */
public record RuleChangePending(UUID teamId, UUID versionId, String path, int versionNo, UUID memberId,
		String memberName) {
}
