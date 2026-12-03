package dev.teamai.observability;

import java.util.concurrent.atomic.AtomicLong;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 팀·활성 팀원·에이전트 세션 수를 주기적으로 읽어 Prometheus 게이지로 노출한다. */
@Component
public class TeamAiMetrics {

	private static final Logger log = LoggerFactory.getLogger(TeamAiMetrics.class);

	private final JdbcClient sql;
	private final AtomicLong teamsTotal = new AtomicLong();
	private final AtomicLong membersTotal = new AtomicLong();
	private final AtomicLong sessionsTotal = new AtomicLong();

	TeamAiMetrics(JdbcClient sql, MeterRegistry registry) {
		this.sql = sql;
		Gauge.builder("teamai.teams.total", teamsTotal, AtomicLong::doubleValue)
			.description("Total number of teams")
			.register(registry);
		Gauge.builder("teamai.members.total", membersTotal, AtomicLong::doubleValue)
			.description("Active members (excluding removed members)")
			.register(registry);
		Gauge.builder("teamai.sessions.total", sessionsTotal, AtomicLong::doubleValue)
			.description("Total number of agent sessions")
			.register(registry);
	}

	@EventListener(ApplicationReadyEvent.class)
	public void refreshOnReady() {
		refresh();
	}

	@Scheduled(fixedDelayString = "${teamai.observability.metrics-refresh-ms:60000}",
			initialDelayString = "${teamai.observability.metrics-refresh-ms:60000}")
	public void refresh() {
		try {
			Counts counts = sql.sql("""
					select
						(select count(*) from team) as teams_total,
						(select count(*) from member where removed_at is null) as members_total,
						(select count(*) from agent_session) as sessions_total
					""").query((rs, rowNum) -> new Counts(
					rs.getLong("teams_total"),
					rs.getLong("members_total"),
					rs.getLong("sessions_total")))
				.single();
			teamsTotal.set(counts.teams());
			membersTotal.set(counts.members());
			sessionsTotal.set(counts.sessions());
		}
		catch (RuntimeException e) {
			log.warn("failed to refresh teamai metrics", e);
		}
	}

	private record Counts(long teams, long members, long sessions) {
	}

}
