package dev.teamai.digest;

import java.time.Duration;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** 디스코드 웹훅으로 메시지 하나를 보낸다. 실패하면 예외를 던진다. */
@Component
class DiscordWebhook {

	private final RestClient http;

	DiscordWebhook() {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(5));
		factory.setReadTimeout(Duration.ofSeconds(10));
		this.http = RestClient.builder().requestFactory(factory).build();
	}

	void send(String webhookUrl, String content) {
		http.post()
			.uri(webhookUrl)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("content", content, "allowed_mentions", Map.of("parse", new String[0])))
			.retrieve()
			.toBodilessEntity();
	}

}
