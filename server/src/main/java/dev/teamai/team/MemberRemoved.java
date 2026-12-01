package dev.teamai.team;

import java.time.Instant;
import java.util.UUID;

/** 팀장이 팀원을 내보냈다(team/01). 같은 트랜잭션에서 받아 맡은 카드를 담당 없음으로 바꾼다. 다시 내보내면 발행하지 않는다. */
public record MemberRemoved(UUID teamId, UUID memberId, Instant removedAt) {
}
