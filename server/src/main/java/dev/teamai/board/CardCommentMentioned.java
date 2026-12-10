package dev.teamai.board;

import java.util.List;
import java.util.UUID;

/**
 * 카드 댓글이 같은 팀 팀원을 {@code @이름}으로 불렀다. 쓴 사람 자신은 빠진다. alerts 모듈이 커밋 뒤 받아 디스코드로 알린다.
 * @param excerpt 비밀을 가린 댓글 앞부분(최대 100자).
 * @param everyone {@code @전체}·{@code @everyone}으로 팀 전체를 불렀다. 이때 {@code mentionedMemberIds}는 쓴 사람을 뺀 지금
 * 팀원 전부이고, 알림은 1:1 메시지가 아니라 팀 채널에 한 번 올린다.
 */
public record CardCommentMentioned(UUID teamId, UUID cardId, int cardNumber, String cardTitle, String authorName,
		List<UUID> mentionedMemberIds, String excerpt, boolean everyone) {
}
