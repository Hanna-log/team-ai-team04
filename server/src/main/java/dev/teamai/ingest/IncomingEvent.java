package dev.teamai.ingest;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 훅 스크립트(.teamai/hooks/send.sh)가 보내는 이벤트 형식. Claude Code 훅 입력 전체가 아니라 필요한 필드만 담는다.
 * {@code prompt}는 팀원이 .teamai/local.json에서 sharePrompts를 켰을 때만 온다.
 */
public record IncomingEvent(@NotBlank @Size(max = 100) String eventId,
		@NotBlank @Pattern(regexp = "SessionStart|UserPromptSubmit|PostToolUse|PostToolUseFailure|Stop|SessionEnd") String event,
		@Size(max = 30) String agent, @NotBlank @Size(max = 100) String sessionId, Instant occurredAt,
		@Size(max = 100) String toolName, @Size(max = 4000) String filePath, @Size(max = 4000) String testCommand,
		@Pattern(regexp = "passed|failed") String testResult, @Size(max = 100) String source,
		@Size(max = 100) String reason, @Size(max = 200_000) String prompt) {
}
