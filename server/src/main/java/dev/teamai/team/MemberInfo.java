package dev.teamai.team;

import java.time.Instant;
import java.util.UUID;

/**
 * 팀원 공개 정보. 키 원문은 포함하지 않는다. {@code discordUserId}는 알림에서 @로 부를 디스코드 아이디(없으면 {@code null}).
 * {@code kitVersion}·{@code kitSeenAt}은 훅이 마지막으로 알려 준 키트 버전과 그때(ops/01). {@code kitOutdated}는 서버가 아는 최신
 * 키트보다 낮을 때 참이다(버전을 싣지 않는 옛 키트도 참, 아직 아무것도 안 보냈으면 거짓). {@code githubLogin}은 팀원이 웹 내
 * 설정에 넣은 GitHub 아이디(없으면 {@code null})로, GitHub 이슈 카드의 담당자를 팀원과 잇는 데 쓴다.
 */
public record MemberInfo(UUID id, UUID teamId, String name, String agent, Instant createdAt, String keyPrefix,
		Instant keyIssuedAt, String discordUserId, Instant removedAt, String kitVersion, Instant kitSeenAt,
		boolean kitOutdated, String githubLogin) {

	public MemberInfo(UUID id, UUID teamId, String name, String agent, Instant createdAt, String keyPrefix,
			Instant keyIssuedAt, String discordUserId, Instant removedAt, String kitVersion, Instant kitSeenAt,
			boolean kitOutdated) {
		this(id, teamId, name, agent, createdAt, keyPrefix, keyIssuedAt, discordUserId, removedAt, kitVersion,
				kitSeenAt, kitOutdated, null);
	}

	public MemberInfo(UUID id, UUID teamId, String name, String agent, Instant createdAt, String keyPrefix,
			Instant keyIssuedAt, String discordUserId, Instant removedAt) {
		this(id, teamId, name, agent, createdAt, keyPrefix, keyIssuedAt, discordUserId, removedAt, null, null, false);
	}

	public MemberInfo(UUID id, UUID teamId, String name, String agent, Instant createdAt, String keyPrefix,
			Instant keyIssuedAt, String discordUserId) {
		this(id, teamId, name, agent, createdAt, keyPrefix, keyIssuedAt, discordUserId, null);
	}

	/** 내보낸 팀원('나간 팀원'). 지난 기록의 이름에는 쓰지만 지금 작업 중·겹침·알림·@부르기에서는 뺀다. */
	public boolean removed() {
		return removedAt != null;
	}

	/** 다른 팀원에게 보일 때: 디스코드 아이디를 뺀다. */
	public MemberInfo withoutDiscordId() {
		return new MemberInfo(id, teamId, name, agent, createdAt, keyPrefix, keyIssuedAt, null, removedAt, kitVersion,
				kitSeenAt, kitOutdated, githubLogin);
	}
}
