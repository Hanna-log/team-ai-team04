package dev.teamai.alerts;

import java.time.Duration;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 디스코드 봇으로 한 사람에게 1:1 메시지(DM)를 보낸다. 웹훅은 DM을 못 보내서 카드 댓글의 {@code @이름} 부르기에만 쓴다.
 * 봇 토큰({@code TEAMAI_DISCORD_BOT_TOKEN})이 없으면 꺼져 있고, 그때는 지금처럼 채널 웹훅으로 보낸다. 봇은 받는 사람과 같은
 * 디스코드 서버에 들어가 있어야 DM을 보낼 수 있다. 실패하면 예외를 던진다(받는 쪽이 DM을 막아 둔 경우 등).
 */
@Component
class DiscordBot {

	private final RestClient http;

	private final String token;

	DiscordBot(@Value("${teamai.discord.bot-token:}") String token,
			@Value("${teamai.discord.api-base:https://discord.com/api/v10}") String apiBase) {
		this.token = token == null ? "" : token.strip();
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(5));
		factory.setReadTimeout(Duration.ofSeconds(10));
		this.http = RestClient.builder()
			.baseUrl(apiBase)
			.requestFactory(factory)
			.defaultHeader(HttpHeaders.AUTHORIZATION, "Bot " + this.token)
			.build();
	}

	boolean enabled() {
		return !token.isEmpty();
	}

	/** DM 방을 열고(이미 있으면 그 방) 메시지 하나를 보낸다. 본문 안의 @는 아무도 부르지 않는다. */
	void dm(String discordUserId, String content) {
		Map<?, ?> channel = http.post()
			.uri("/users/@me/channels")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("recipient_id", discordUserId))
			.retrieve()
			.body(Map.class);
		Object channelId = channel == null ? null : channel.get("id");
		if (channelId == null) {
			throw new IllegalStateException("DM 방 아이디가 없습니다.");
		}
		http.post()
			.uri("/channels/{id}/messages", channelId)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("content", content, "allowed_mentions", Map.of("parse", new String[0])))
			.retrieve()
			.toBodilessEntity();
	}

}
