package dev.teamai.session;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 지금 작업 중인 일 하나: 진행 중 AI 세션 하나 또는 팀원 한 명의 최근 직접 작업(사람 작업) 스냅숏 하나.
 *
 * @param agent 세션 에이전트(claude-code·codex·antigravity). 직접 작업이면 {@code null}
 * @param cardId 세션에 연결된 작업 카드. 없거나 직접 작업이면 {@code null}
 * @param files 실제로 바뀐 파일(저장소 상대 경로)
 * @param source 직접 작업의 가장 최근 출처({@link #IDE} 또는 {@link #GIT}). AI 세션이면 {@code null}
 */
public record ActiveWork(UUID memberId, boolean humanWork, String agent, String sessionId, UUID cardId,
		List<String> files, Instant lastActiveAt, String source) {

	/** IDE(IntelliJ 확장)가 보낸 편집 중 스냅숏. */
	public static final String IDE = "ide";

	/** 로컬 git 훅이 보낸 스냅숏. */
	public static final String GIT = "git";

	public ActiveWork(UUID memberId, boolean humanWork, String agent, String sessionId, UUID cardId,
			List<String> files, Instant lastActiveAt) {
		this(memberId, humanWork, agent, sessionId, cardId, files, lastActiveAt, null);
	}

}
