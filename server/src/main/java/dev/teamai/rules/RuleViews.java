package dev.teamai.rules;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 공용 규칙 이력 화면·경고 띠·매일 요약에 쓰는 보기. */
public final class RuleViews {

	private RuleViews() {
	}

	/**
	 * 주의할 변경 하나(경고 띠·매일 요약). 승인 대기 버전과, 상태와 상관없이 숨은 지시 의심이 있는 파일의 최신 버전이다.
	 */
	public record PendingChange(UUID versionId, String path, int versionNo, String status, String memberName,
			Instant occurredAt, List<HiddenInstructionScanner.Finding> findings, boolean suspicious) {

		public PendingChange(UUID versionId, String path, int versionNo, String status, String memberName,
				Instant occurredAt, List<HiddenInstructionScanner.Finding> findings) {
			this(versionId, path, versionNo, status, memberName, occurredAt, findings, !findings.isEmpty());
		}
	}

	/** 승인 결과. */
	public record Approval(UUID versionId, String status, String approvedByName, Instant approvedAt,
			int supersededCount) {
	}

	/** 파일 하나의 요약(공용 규칙 목록). */
	public record FileSummary(String path, int latestVersion, int pendingCount, Instant lastChangedAt,
			String lastChangedBy) {
	}

	/** 버전 하나와 바로 앞 버전과의 줄 단위 차이. 기준 버전은 차이가 비어 있다. */
	public record Version(UUID id, String path, int versionNo, String status, String hash, UUID memberId,
			String memberName, Instant occurredAt, boolean truncated, String content, List<DiffLine> diff,
			String approvedByName, Instant approvedAt, List<HiddenInstructionScanner.Finding> findings) {
	}

	/** {@code kind}: same | add | del. */
	public record DiffLine(String kind, String text) {
	}

	public record Overview(List<PendingChange> pending, List<FileSummary> files) {
	}

}
