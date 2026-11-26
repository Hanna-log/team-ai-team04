package dev.teamai.digest;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** 디스코드 웹훅으로 메시지 하나를 보낸다. 실패하면 예외를 던진다. 매일 요약과 실시간 알림이 함께 쓴다. */
@Component
public class DiscordWebhook {

	private final RestClient http;

	DiscordWebhook() {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(5));
		factory.setReadTimeout(Duration.ofSeconds(10));
		this.http = RestClient.builder().requestFactory(factory).build();
	}

	void send(String webhookUrl, String content) {
		send(webhookUrl, content, List.of());
	}

	/** {@code mentionUserIds}에 있는 사용자만 실제로 불린다(다른 @everyone·역할 부르기는 막는다). */
	public void send(String webhookUrl, String content, List<String> mentionUserIds) {
		http.post()
			.uri(webhookUrl)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("content", content, "allowed_mentions",
					Map.of("parse", new String[0], "users", List.copyOf(mentionUserIds))))
			.retrieve()
			.toBodilessEntity();
	}

}
