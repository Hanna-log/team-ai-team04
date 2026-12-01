package dev.teamai.observability;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.teamai.common.ApiException;
import dev.teamai.observability.ObservabilitySettings.Mode;
import dev.teamai.observability.ObservabilitySettings.Provider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ObservabilityService {

	public static final long RETENTION_SECONDS = 7 * 24 * 60 * 60;
	private static final int RECENT_POINTS = 120;
	private static final SecureRandom RANDOM = new SecureRandom();

	private final JdbcClient sql;
	private final Clock clock;
	private final boolean enabled;
	private final int slots;

	private final dev.teamai.team.TeamService teams;

	public ObservabilityService(JdbcClient sql, Optional<Clock> clock,
			@Value("${teamai.observability.enabled:false}") boolean enabled,
			@Value("${teamai.observability.slots:3}") int slots, dev.teamai.team.TeamService teams) {
		this.teams = teams;
		if (slots < 0 || slots > 5) {
			throw new IllegalArgumentException("teamai.observability.slots must be between 0 and 5");
		}
		this.sql = sql;
		this.clock = clock.orElse(Clock.systemUTC());
		this.enabled = enabled;
		this.slots = slots;
	}

	public record View(boolean enabled, ObservabilitySettings settings, boolean keyActive, List<MetricBucket.Point> points) {}

	@Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
	public View read(UUID teamId) {
		var off = new ObservabilitySettings(Mode.OFF, null, null);
		if (!enabled) {
			return new View(false, off, false, List.of());
		}
		var state = sql.sql("""
				select mode, provider, dashboard_url, key_hash is not null as key_active
				from team_observability where team_id = :team
				""").param("team", teamId).query((row, index) -> {
			String provider = row.getString("provider");
			return new View(true, new ObservabilitySettings(Mode.valueOf(row.getString("mode")),
					provider == null ? null : Provider.valueOf(provider), row.getString("dashboard_url")),
					row.getBoolean("key_active"), List.of());
		}).optional().orElse(new View(true, off, false, List.of()));
		if (state.settings().mode() != Mode.BASIC) {
			return state;
		}
		long now = clock.instant().getEpochSecond();
		var points = sql.sql("""
				select * from observability_bucket where team_id = :team
				and start_second between :since and :until order by start_second desc limit :limit
				""").param("team", teamId).param("since", now - RECENT_POINTS * MetricBucket.WINDOW_SECONDS)
				.param("until", now).param("limit", RECENT_POINTS)
				.query((row, index) -> new MetricBucket(row.getLong("start_second"), row.getInt("requests"),
						row.getInt("errors"), Arrays.stream((Integer[]) row.getArray("latency_counts").getArray())
								.mapToInt(Integer::intValue).toArray()).point())
				.list().reversed();
		return new View(true, state.settings(), state.keyActive(), points);
	}

	@Transactional
	public void configure(UUID teamId, ObservabilitySettings settings) {
		requireEnabled();
		// Lock a PostgreSQL row before reading free slots across all server instances.
		sql.sql("select id from observability_capacity where id = 1 for update").query(Integer.class).single();
		if (settings.mode() == Mode.BASIC) {
			if (sql.sql("select slot from team_observability where team_id = :team and mode = 'BASIC'")
					.param("team", teamId).query(Integer.class).optional().isPresent()) {
				return;
			}
			int slot = sql.sql("""
					select min(candidate) from generate_series(1, :slots) candidate
					where not exists (select 1 from team_observability where slot = candidate)
					having count(*) > 0 and (select count(*) from team_observability where slot is not null) < :slots
					""").param("slots", slots).query(Integer.class).optional()
					.orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "기본 제공 슬롯이 모두 사용 중입니다."));
			sql.sql("""
					insert into team_observability (team_id, mode, slot) values (:team, 'BASIC', :slot)
					on conflict (team_id) do update set mode = 'BASIC', slot = excluded.slot,
					provider = null, dashboard_url = null
					""").param("team", teamId).param("slot", slot).update();
			return;
		}
		sql.sql("""
				insert into team_observability (team_id, mode, provider, dashboard_url)
				values (:team, :mode, :provider, :url)
				on conflict (team_id) do update set mode = excluded.mode, provider = excluded.provider,
				dashboard_url = excluded.dashboard_url, slot = null, key_hash = null
				""").param("team", teamId).param("mode", settings.mode().name())
				.param("provider", settings.provider() == null ? null : settings.provider().name(), java.sql.Types.VARCHAR)
				.param("url", settings.dashboardUrl(), java.sql.Types.VARCHAR).update();
	}

	public String issue(UUID teamId) {
		requireEnabled();
		String key = "tai_o_" + HexFormat.of().formatHex(RANDOM.generateSeed(24));
		updateKey(teamId, key);
		return key;
	}

	public void revoke(UUID teamId) {
		requireEnabled();
		updateKey(teamId, null);
	}

	private void updateKey(UUID teamId, String key) {
		int changed = sql.sql("""
				update team_observability set key_hash = encode(sha256(convert_to(:key, 'UTF8')), 'hex')
				where team_id = :team and mode = 'BASIC'
				""").param("team", teamId).param("key", key, java.sql.Types.VARCHAR).update();
		if (changed == 0) {
			throw new ApiException(HttpStatus.CONFLICT, "기본 제공을 먼저 설정해 주세요.");
		}
	}

	@Transactional
	public void collect(String authorization, MetricBucket bucket) {
		requireEnabled();
		if (authorization == null || !authorization.matches("(?i:Bearer) tai_o_[a-f0-9]{48}")) {
			throw ApiException.unauthorized();
		}
		UUID teamId = sql.sql("""
				select team_id from team_observability
				where key_hash = encode(sha256(convert_to(:key, 'UTF8')), 'hex') and mode = 'BASIC' for update
				""").param("key", authorization.substring(7)).query(UUID.class).optional()
				.orElseThrow(ApiException::unauthorized);
		// 삭제 예정 팀의 수집 전용 키도 막는다(ops/01).
		teams.requireActiveTeam(teamId);
		long now = clock.instant().getEpochSecond();
		if (bucket.startSecond() < now - RETENTION_SECONDS
				|| bucket.startSecond() > now - MetricBucket.WINDOW_SECONDS + 5) {
			throw ApiException.badRequest("완료된 30초 구간을 보내 주세요. 보관 기간은 7일입니다.");
		}
		String counts = Arrays.toString(bucket.latencyCounts()).replace('[', '{').replace(']', '}');
		int accepted = sql.sql("""
				insert into observability_bucket as bucket (team_id, start_second, requests, errors, latency_counts)
				values (:team, :start, :requests, :errors, cast(:counts as integer[]))
				on conflict (team_id, start_second) do update set requests = excluded.requests
				where bucket.requests = excluded.requests and bucket.errors = excluded.errors
				and bucket.latency_counts = excluded.latency_counts
				""").param("team", teamId).param("start", bucket.startSecond())
				.param("requests", bucket.requests()).param("errors", bucket.errors()).param("counts", counts).update();
		if (accepted == 0) {
			throw new ApiException(HttpStatus.CONFLICT, "이 구간에 이미 다른 지표가 저장되어 있습니다.");
		}
	}

	@Scheduled(fixedDelayString = "${teamai.observability.cleanup-delay-ms:3600000}")
	public void deleteExpiredBuckets() {
		sql.sql("delete from observability_bucket where start_second < :cutoff")
				.param("cutoff", clock.instant().getEpochSecond() - RETENTION_SECONDS).update();
	}

	public void requireEnabled() {
		if (!enabled) {
			throw ApiException.notFound("팀 관측 기능이 비활성 상태입니다.");
		}
	}

}
