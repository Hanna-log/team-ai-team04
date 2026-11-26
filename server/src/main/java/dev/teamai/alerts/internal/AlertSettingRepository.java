package dev.teamai.alerts.internal;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlertSettingRepository extends JpaRepository<AlertSetting, UUID> {

	/**
	 * 같은 알림을 {@code cutoff} 뒤에 이미 보냈으면 0, 아니면 보냄으로 잡고 1. 동시에 두 번 와도 한 번만 잡힌다. (보낸 기록 표
	 * {@code alert_sent}는 엔티티 없이 이 쿼리로만 쓴다.)
	 */
	@Modifying
	@Query(value = """
			insert into alert_sent (team_id, dedup_key, sent_at) values (:teamId, :key, :now)
			on conflict (team_id, dedup_key) do update set sent_at = excluded.sent_at
			where alert_sent.sent_at < :cutoff
			""", nativeQuery = true)
	int claim(@Param("teamId") UUID teamId, @Param("key") String key, @Param("now") Instant now,
			@Param("cutoff") Instant cutoff);

}
