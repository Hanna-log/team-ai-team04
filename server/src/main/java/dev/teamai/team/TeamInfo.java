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

	/**
	 * 팀 데이터 보관 정책(ops/01).
	 * @param promptRetentionDays 원문 보존 기간(30·90·180일), {@code null}이면 무기한.
	 * @param deletionScheduledAt 삭제 예정으로 둔 때, 아니면 {@code null}.
	 * @param deleteAfter 이때가 지나면 실제로 지운다({@code deletionScheduledAt} + 30일).
	 */
	public record DataPolicy(Integer promptRetentionDays, Instant deletionScheduledAt, Instant deleteAfter) {
	}

}
