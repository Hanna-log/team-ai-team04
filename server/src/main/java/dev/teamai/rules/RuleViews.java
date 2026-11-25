package dev.teamai.rules;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 공용 규칙 이력 화면·경고 띠·매일 요약에 쓰는 보기. */
public final class RuleViews {

	private RuleViews() {
	}

	/** 승인 대기 변경 하나(경고 띠·매일 요약). */
	public record PendingChange(UUID versionId, String path, int versionNo, String memberName, Instant occurredAt) {
	}

	/** 파일 하나의 요약(공용 규칙 목록). */
	public record FileSummary(String path, int latestVersion, int pendingCount, Instant lastChangedAt,
			String lastChangedBy) {
	}

	/** 버전 하나와 바로 앞 버전과의 줄 단위 차이. 기준 버전은 차이가 비어 있다. */
	public record Version(UUID id, String path, int versionNo, String status, String hash, String memberName,
			Instant occurredAt, boolean truncated, String content, List<DiffLine> diff) {
	}

	/** {@code kind}: same | add | del. */
	public record DiffLine(String kind, String text) {
	}

	public record Overview(List<PendingChange> pending, List<FileSummary> files) {
	}

}
