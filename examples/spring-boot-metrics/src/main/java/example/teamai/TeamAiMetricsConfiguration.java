package example.teamai;

import java.net.URI;
import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Import explicitly into a Spring Boot app. The sender is enabled only when its endpoint is configured. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty("teamai.metrics.endpoint")
@EnableScheduling
public class TeamAiMetricsConfiguration {

	@Bean
	TeamAiMetricsSender teamAiMetricsSender() {
		return new TeamAiMetricsSender(Clock.systemUTC());
	}

	@Bean
	Publisher teamAiMetricsPublisher(TeamAiMetricsSender sender,
			@Value("${teamai.metrics.endpoint}") URI endpoint, @Value("${teamai.metrics.key}") String key) {
		if (endpoint.getHost() == null || endpoint.getRawUserInfo() != null || endpoint.getRawQuery() != null
				|| endpoint.getRawFragment() != null || !"/v1/observability/buckets".equals(endpoint.getPath())) {
			throw new IllegalArgumentException("Invalid Team AI metrics endpoint");
		}
		boolean localHttp = "http".equals(endpoint.getScheme())
				&& ("localhost".equals(endpoint.getHost()) || "127.0.0.1".equals(endpoint.getHost()));
		if (!"https".equals(endpoint.getScheme()) && !localHttp) {
			throw new IllegalArgumentException("Team AI metrics requires HTTPS outside loopback");
		}
		return new Publisher(sender, endpoint, key);
	}

	static final class Publisher {
		private static final System.Logger LOG = System.getLogger(Publisher.class.getName());

		private final TeamAiMetricsSender sender;
		private final URI endpoint;
		private final String key;

		Publisher(TeamAiMetricsSender sender, URI endpoint, String key) {
			this.sender = sender;
			this.endpoint = endpoint;
			this.key = key;
		}

		@Scheduled(fixedDelay = 1000)
		void tick() {
			try {
				sender.publish(endpoint, key);
			}
			catch (java.io.IOException e) {
				LOG.log(System.Logger.Level.WARNING, "Team AI metrics upload failed");
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}
}
