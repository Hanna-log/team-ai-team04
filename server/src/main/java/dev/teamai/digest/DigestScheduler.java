package dev.teamai.digest;

import java.time.Clock;
import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** 매분 깨어 보내는 시각이 지난 팀에 오늘의 요약을 보낸다. 하루 한 번은 digest_delivery가 지킨다. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "teamai.digest.scheduler.enabled", havingValue = "true", matchIfMissing = true)
class DigestScheduler {

	private final DigestService digests;

	private final Clock clock;

	DigestScheduler(DigestService digests, Optional<Clock> clock) {
		this.digests = digests;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	@Scheduled(cron = "0 * * * * *")
	void tick() {
		digests.runDue(clock.instant());
	}

}
