package dev.teamai.digest.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DigestSettingRepository extends JpaRepository<DigestSetting, UUID> {

	List<DigestSetting> findByEnabledTrue();

	/** 팀·날짜를 먼저 잡는다. 이미 잡혀 있으면 0(같은 날 두 번 보내지 않음). */
	@Modifying
	@Query(value = """
			insert into digest_delivery (team_id, digest_date, claimed_at)
			values (:teamId, :date, :at)
			on conflict (team_id, digest_date) do nothing
			""", nativeQuery = true)
	int claimDay(@Param("teamId") UUID teamId, @Param("date") LocalDate date, @Param("at") Instant at);

	@Modifying
	@Query(value = "update digest_delivery set result = :result where team_id = :teamId and digest_date = :date",
			nativeQuery = true)
	int markDay(@Param("teamId") UUID teamId, @Param("date") LocalDate date, @Param("result") String result);

}
