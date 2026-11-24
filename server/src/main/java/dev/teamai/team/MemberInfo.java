package dev.teamai.team;

import java.time.Instant;
import java.util.UUID;

/** 팀원 공개 정보. 키 원문은 포함하지 않는다. */
public record MemberInfo(UUID id, UUID teamId, String name, String agent, Instant createdAt, String keyPrefix,
		Instant keyIssuedAt) {
}
