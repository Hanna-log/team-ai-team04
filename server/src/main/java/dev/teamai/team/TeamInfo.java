package dev.teamai.team;

import java.time.Instant;
import java.util.UUID;

public record TeamInfo(UUID id, String name, Instant createdAt) {

	/** 팀을 만들 때 한 번만 돌려주는 팀 키 포함 응답. */
	public record Created(UUID id, String name, Instant createdAt, String teamKey) {
	}

	/** 기록 키를 발급할 때 한 번만 돌려주는 응답. */
	public record IssuedKey(UUID memberId, String memberName, String key, Instant issuedAt) {
	}

	/**
	 * 연동 키 상태. 원문({@code key})은 발급·재발급 응답에서만 채우고 그 밖에는 {@code null}.
	 * @param active 쓸 수 있는 연동 키가 있으면 true.
	 */
	public record IntegrationKey(boolean active, String keyPrefix, Instant issuedAt, String key) {
	}

}
