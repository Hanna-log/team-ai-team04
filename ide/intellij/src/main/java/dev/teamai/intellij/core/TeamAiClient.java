package dev.teamai.intellij.core;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** 서버와 짧은 제한 시간으로 말한다. 백그라운드 스레드에서만 부른다. 오류 메시지에 키를 넣지 않는다. */
public final class TeamAiClient {

	public static final Duration TIMEOUT = Duration.ofSeconds(3);

	private final TeamAiConfig config;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

	public TeamAiClient(TeamAiConfig config) {
		this.config = config;
	}

	public record Me(String teamId, String memberId) {
	}

	public Me me() throws IOException {
		JsonObject o = JsonParser.parseString(get("/api/me")).getAsJsonObject();
		String member = o.has("member") && o.get("member").isJsonObject()
				? o.getAsJsonObject("member").get("id").getAsString() : null;
		return new Me(o.getAsJsonObject("team").get("id").getAsString(), member);
	}

	public WorkingNow workingNow(String teamId, String path) throws IOException {
		String q = path == null ? "" : "?path=" + URLEncoder.encode(path, StandardCharsets.UTF_8);
		return WorkingNow.parse(get("/api/teams/" + teamId + "/working-now" + q));
	}

	/** 편집 중인 파일 경로만 보낸다(내용 없음). */
	public void sendEditing(List<String> files, Instant at) throws IOException {
		send(HttpRequest.newBuilder(URI.create(config.serverUrl() + "/v1/events"))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(editingEvent(files, at, UUID.randomUUID().toString()))));
	}

	static String editingEvent(List<String> files, Instant at, String eventId) {
		JsonObject o = new JsonObject();
		o.addProperty("eventId", "ide-" + eventId);
		o.addProperty("event", "HumanWork");
		o.addProperty("agent", "intellij");
		o.addProperty("sessionId", "ide-editing");
		o.addProperty("occurredAt", at.toString());
		JsonArray a = new JsonArray();
		files.forEach(a::add);
		o.add("changedFiles", a);
		return o.toString();
	}

	private String get(String path) throws IOException {
		return send(HttpRequest.newBuilder(URI.create(config.serverUrl() + path)).GET());
	}

	private String send(HttpRequest.Builder b) throws IOException {
		HttpRequest req = b.timeout(TIMEOUT).header("Authorization", config.authorization()).build();
		try {
			HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (res.statusCode() / 100 != 2) {
				throw new IOException("team-ai 서버 응답 " + res.statusCode());
			}
			return res.body();
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("중단됨");
		}
	}

}
