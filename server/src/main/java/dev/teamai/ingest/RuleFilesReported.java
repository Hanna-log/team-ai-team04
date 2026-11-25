package dev.teamai.ingest;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 훅이 바뀐 공용 규칙 파일 내용을 보냈을 때 이벤트 저장 뒤 발행된다. rules 모듈이 받아 파일별 버전으로 남긴다. 내용은 이미 가려져
 * 있다.
 */
public record RuleFilesReported(UUID teamId, UUID memberId, String memberName, Instant occurredAt, List<File> files) {

	public record File(String path, String content, boolean truncated) {
	}

}
