package dev.teamai.ingest;

import java.time.Instant;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * 훅 스크립트(.teamai/hooks/send.sh)가 보내는 이벤트 형식. Claude Code 훅 입력 전체가 아니라 필요한 필드만 담는다.
 * {@code prompt}는 팀원이 .teamai/local.json에서 sharePrompts를 켰을 때만 오며, {@code changedFiles}는
 * Stop/SessionEnd에서 git 상태 비교가 성공했을 때만 선택적으로 포함된다(구버전 훅·비-git 환경은 생략).
 * {@code HumanWork}는 AI 세션이 아닌 로컬 git 훅(커밋·브랜치 이동·pull)이 보내는 팀원의 직접 작업 스냅숏이며 {@code changedFiles}만 쓴다.
 * {@code overlapContinuedCards}는 PostToolUse에서 팀원이 작업 전 겹침 경고를 보고 계속하기를 고른 상대 카드 ID다(선택).
 * {@code ruleFiles}는 마지막으로 보낸 해시와 달라진 공용 규칙 파일의 내용이다(선택, 옛 훅은 보내지 않음).
 * {@code ArchCheck}는 Stop 훅이 돌린 아키텍처 검사의 결과이며 {@code archCheck}만 쓴다.
 */
public record IncomingEvent(@NotBlank @Size(max = 100) String eventId,
		@NotBlank @Pattern(regexp = "SessionStart|UserPromptSubmit|PostToolUse|PostToolUseFailure|Stop|SessionEnd|HumanWork|ArchCheck|SetupCheck") String event,
		@Size(max = 30) String agent, @NotBlank @Size(max = 100) String sessionId, Instant occurredAt,
		@Size(max = 100) String toolName, @Size(max = 4000) String filePath, @Size(max = 4000) String testCommand,
		@Pattern(regexp = "passed|failed") String testResult, @Size(max = 100) String source,
		@Size(max = 100) String reason, @Size(max = 200_000) String prompt,
		@Size(max = 500) List<@Size(max = 4000) String> changedFiles, @Size(max = 100) String cardId,
		@Size(max = 20) List<@Size(max = 100) String> overlapContinuedCards,
		@Size(max = 50) List<@Valid RuleFile> ruleFiles, @Valid ArchCheck archCheck, @Valid Commit commit,
		@Size(max = 60) String kitVersion, Boolean sharePrompts, @Size(max = 500) String branch) {

	/** {@code branch}는 SessionStart·Stop에서 카드 ID 없이 열린 AI 세션의 지금 브랜치다(선택, 옛 키트는 보내지 않음). */
	public IncomingEvent(String eventId, String event, String agent, String sessionId, Instant occurredAt,
			String toolName, String filePath, String testCommand, String testResult, String source, String reason,
			String prompt, List<String> changedFiles, String cardId, List<String> overlapContinuedCards,
			List<RuleFile> ruleFiles, ArchCheck archCheck, Commit commit, String kitVersion, Boolean sharePrompts) {
		this(eventId, event, agent, sessionId, occurredAt, toolName, filePath, testCommand, testResult, source, reason,
				prompt, changedFiles, cardId, overlapContinuedCards, ruleFiles, archCheck, commit, kitVersion,
				sharePrompts, null);
	}

	/**
	 * {@code kitVersion}은 키트의 {@code .teamai/VERSION}(옛 키트는 보내지 않음), {@code sharePrompts}는 그 팀원의 원문 공유 상태다
	 * (ops/01, 둘 다 선택). 모양이 틀린 버전은 버리고 옛 키트처럼 다룬다.
	 */
	public IncomingEvent(String eventId, String event, String agent, String sessionId, Instant occurredAt,
			String toolName, String filePath, String testCommand, String testResult, String source, String reason,
			String prompt, List<String> changedFiles, String cardId, List<String> overlapContinuedCards,
			List<RuleFile> ruleFiles, ArchCheck archCheck, Commit commit) {
		this(eventId, event, agent, sessionId, occurredAt, toolName, filePath, testCommand, testResult, source, reason,
				prompt, changedFiles, cardId, overlapContinuedCards, ruleFiles, archCheck, commit, null, null);
	}

	public IncomingEvent(String eventId, String event, String agent, String sessionId, Instant occurredAt,
			String toolName, String filePath, String testCommand, String testResult, String source, String reason,
			String prompt, List<String> changedFiles, String cardId, List<String> overlapContinuedCards,
			List<RuleFile> ruleFiles, ArchCheck archCheck) {
		this(eventId, event, agent, sessionId, occurredAt, toolName, filePath, testCommand, testResult, source, reason,
				prompt, changedFiles, cardId, overlapContinuedCards, ruleFiles, archCheck, null);
	}

	/**
	 * 직접 작업 커밋({@code HumanWork}의 post-commit에서만 온다, 옛 훅은 보내지 않음). 메시지는 첫 줄이며 훅과 서버에서 비밀을 가린다.
	 * @param files 그 커밋이 바꾼 파일(작업 트리 제외).
	 */
	public record Commit(@NotBlank @Pattern(regexp = "[0-9a-fA-F]{4,40}") String hash, @Size(max = 2000) String message,
			@Size(max = 500) String branch, @Size(max = 500) List<@Size(max = 4000) String> files) {
	}

	/**
	 * 세션 끝 아키텍처 검사 결과({@code ArchCheck} 이벤트에서만 쓴다, 옛 훅은 보내지 않음).
	 * @param result {@code passed}(통과), {@code failed}(실패), {@code timeout}(시간 초과).
	 * @param summary 어긴 규칙과 파일의 짧은 요약. 서버에서 한 번 더 가린다.
	 * @param kind 실패 종류. {@code n-plus-one}(쿼리 수 상한 초과)만 있고, 없으면 일반 실패.
	 */
	public record ArchCheck(@NotBlank @Pattern(regexp = "passed|failed|timeout") String result,
			@Size(max = 4000) String summary, @PositiveOrZero Long durationMs,
			@Pattern(regexp = "n-plus-one") String kind) {

		public ArchCheck(String result, String summary, Long durationMs) {
			this(result, summary, durationMs, null);
		}
	}

	public IncomingEvent(String eventId, String event, String agent, String sessionId, Instant occurredAt,
			String toolName, String filePath, String testCommand, String testResult, String source, String reason,
			String prompt, List<String> changedFiles, String cardId, List<String> overlapContinuedCards,
			List<RuleFile> ruleFiles) {
		this(eventId, event, agent, sessionId, occurredAt, toolName, filePath, testCommand, testResult, source, reason,
				prompt, changedFiles, cardId, overlapContinuedCards, ruleFiles, null);
	}

	/** 공용 규칙 파일 하나. 훅이 비밀을 가리고 파일당 64KB로 자른다. 서버에서 한 번 더 가린다. */
	public record RuleFile(@NotBlank @Size(max = 1000) String path, @Size(max = 100) String hash,
			@Size(max = 200_000) String content, Boolean truncated) {
	}

	public IncomingEvent(String eventId, String event, String agent, String sessionId, Instant occurredAt,
			String toolName, String filePath, String testCommand, String testResult, String source, String reason,
			String prompt, List<String> changedFiles) {
		this(eventId, event, agent, sessionId, occurredAt, toolName, filePath, testCommand, testResult, source, reason,
				prompt, changedFiles, null, null, null);
	}

	public IncomingEvent(String eventId, String event, String agent, String sessionId, Instant occurredAt,
			String toolName, String filePath, String testCommand, String testResult, String source, String reason,
			String prompt, List<String> changedFiles, String cardId) {
		this(eventId, event, agent, sessionId, occurredAt, toolName, filePath, testCommand, testResult, source, reason,
				prompt, changedFiles, cardId, null, null);
	}

	public IncomingEvent(String eventId, String event, String agent, String sessionId, Instant occurredAt,
			String toolName, String filePath, String testCommand, String testResult, String source, String reason,
			String prompt, List<String> changedFiles, String cardId, List<String> overlapContinuedCards) {
		this(eventId, event, agent, sessionId, occurredAt, toolName, filePath, testCommand, testResult, source, reason,
				prompt, changedFiles, cardId, overlapContinuedCards, null);
	}

}
