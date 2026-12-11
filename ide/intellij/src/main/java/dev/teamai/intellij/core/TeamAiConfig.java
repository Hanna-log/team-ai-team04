package dev.teamai.intellij.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 프로젝트의 {@code .teamai/key}(개인 키)와 {@code .teamai/local.json}(서버 주소)을 훅과 같은 규칙으로 읽는다. 키는 어디에도 출력하지
 * 않으며 {@link #toString()}에도 넣지 않는다.
 */
public final class TeamAiConfig {

	public static final String DEFAULT_SERVER = "http://localhost:8080";

	private final String key;

	private final String serverUrl;

	private final String webUrl;

	/** 이 저장소의 키트 버전({@code .teamai/VERSION}, 없으면 {@code null}). 서버가 옛 키트를 알아보게 이벤트에 싣는다. */
	private final String kitVersion;

	TeamAiConfig(String key, String serverUrl, String webUrl) {
		this(key, serverUrl, webUrl, null);
	}

	TeamAiConfig(String key, String serverUrl, String webUrl, String kitVersion) {
		this.key = key;
		this.serverUrl = serverUrl;
		this.webUrl = webUrl;
		this.kitVersion = kitVersion;
	}

	/** 키가 없거나 비어 있으면 빈 값(확장은 조용히 쉰다). */
	public static Optional<TeamAiConfig> load(Path projectRoot) {
		Path dir = projectRoot.resolve(".teamai");
		String key = readKey(dir.resolve("key"));
		if (key == null) {
			return Optional.empty();
		}
		JsonObject local = readJson(dir.resolve("local.json"));
		String server = trimSlash(string(local, "serverUrl", DEFAULT_SERVER));
		String web = trimSlash(string(local, "webUrl", defaultWeb(server)));
		return Optional.of(new TeamAiConfig(key, server, web, readKitVersion(dir.resolve("VERSION"))));
	}

	/** 훅과 같다: 첫 줄이 {@code [0-9A-Za-z.+-]} 30자 이하일 때만 쓴다. */
	static String readKitVersion(Path file) {
		try {
			for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
				String t = line.strip();
				return t.matches("[0-9A-Za-z.+-]{1,30}") ? t : null;
			}
		}
		catch (IOException | RuntimeException ignored) {
			// 옛 키트는 VERSION이 없다.
		}
		return null;
	}

	public String kitVersion() {
		return kitVersion;
	}

	/** 훅과 같다: 비어 있지 않고 #로 시작하지 않는 첫 줄. */
	static String readKey(Path file) {
		try {
			for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
				String t = line.replace("\r", "").strip();
				if (!t.isEmpty() && !t.startsWith("#")) {
					return t;
				}
			}
		}
		catch (IOException | RuntimeException ignored) {
			// 키 파일이 없거나 못 읽으면 쉰다.
		}
		return null;
	}

	private static JsonObject readJson(Path file) {
		try {
			JsonElement e = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
			return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
		}
		catch (IOException | RuntimeException ignored) {
			return new JsonObject();
		}
	}

	private static String string(JsonObject o, String name, String fallback) {
		JsonElement e = o.get(name);
		if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() && !e.getAsString().isBlank()) {
			return e.getAsString().strip();
		}
		return fallback;
	}

	/** 개발 기본값: 서버가 8080이면 웹은 Vite 5173. 그 밖에는 서버 주소가 웹도 함께 낸다고 본다. */
	static String defaultWeb(String server) {
		return server.endsWith(":8080") ? server.substring(0, server.length() - 5) + ":5173" : server;
	}

	private static String trimSlash(String url) {
		String u = url;
		while (u.endsWith("/")) {
			u = u.substring(0, u.length() - 1);
		}
		return u;
	}

	public String authorization() {
		return "Bearer " + key;
	}

	public String serverUrl() {
		return serverUrl;
	}

	/** 웹의 '지금 작업 중' 화면 주소. */
	public String workingNowPage() {
		return webUrl + "/?tab=now";
	}

	@Override
	public String toString() {
		return "TeamAiConfig[server=" + serverUrl + ", web=" + webUrl + ", key=(hidden)]";
	}

}
