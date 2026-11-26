package dev.teamai.board;

import java.util.List;
import java.util.UUID;

/**
 * 카드 댓글이 같은 팀 팀원을 {@code @이름}으로 불렀다. 쓴 사람 자신은 빠진다. alerts 모듈이 커밋 뒤 받아 디스코드로 알린다.
 * @param excerpt 비밀을 가린 댓글 앞부분(최대 100자).
 */
public record CardCommentMentioned(UUID teamId, UUID cardId, int cardNumber, String cardTitle, String authorName,
		List<UUID> mentionedMemberIds, String excerpt) {
}
