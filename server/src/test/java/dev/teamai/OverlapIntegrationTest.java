package dev.teamai;

import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import dev.teamai.board.CardView;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OverlapIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void sessionEndComparesChangedFilesWithOtherMembersInProgressCardsOfSameTeamOnly() {
		TeamInfo.Created team = createTeam("겹침팀");
		MemberInfo jimin = addMember(team, "지민");
		MemberInfo seojun = addMember(team, "서준");
		String jiminKey = issueKey(team, jimin);
		String seojunKey = issueKey(team, seojun);

		CardView authCard = createCard(team, "로그인 API 고치기", seojun.id(), List.of("auth/**"));
		CardView sharedCard = createCard(team, "공용 설정 정리", seojun.id(), List.of());
		CardView webCard = createCard(team, "계획판 화면", jimin.id(), List.of("web/**"));
		CardView todoCard = createCard(team, "아직 할 일", seojun.id(), List.of("web/**"));
		move(authCard.id(), team.teamKey(), "IN_PROGRESS");
		move(sharedCard.id(), team.teamKey(), "IN_PROGRESS");
		move(webCard.id(), team.teamKey(), "IN_PROGRESS");

		// 서준이 공용 설정 카드로 세션을 열어 server/Config.java를 바꿨다(이 시점엔 지민 카드와 겹치지 않음).
		String seojunSession = "s-" + UUID.randomUUID();
		event(seojunKey, "SessionStart", seojunSession, null, sharedCard.id());
		event(seojunKey, "Stop", seojunSession, List.of("server/Config.java"), null);
		assertThat(overlapsOf(seojunSession, seojunKey)).isEmpty();

		// 지민이 계획판 카드 세션에서 auth 파일·서준 세션이 바꾼 파일·자기 범위 파일을 바꾸고 끝낸다.
		String jiminSession = "j-" + UUID.randomUUID();
		event(jiminKey, "SessionStart", jiminSession, null, webCard.id());
		event(jiminKey, "SessionEnd", jiminSession,
				List.of("auth/Login.java", "server/Config.java", "web/src/App.tsx"), null);

		List<CardView.Overlap> warned = overlapsOf(jiminSession, jiminKey);
		assertThat(warned).extracting(CardView.Overlap::withCardTitle)
			.containsExactlyInAnyOrder("로그인 API 고치기", "공용 설정 정리");
		assertThat(warned).filteredOn(o -> o.withCardId().equals(authCard.id()))
			.singleElement()
			.satisfies(o -> {
				assertThat(o.withMemberName()).isEqualTo("서준");
				assertThat(o.files()).containsExactly("auth/Login.java");
				assertThat(o.detectedAt()).isNotNull();
			});
		assertThat(warned).filteredOn(o -> o.withCardId().equals(sharedCard.id()))
			.singleElement()
			.satisfies(o -> assertThat(o.files()).containsExactly("server/Config.java"));

		// 겹친 두 카드 모두에 기록이 남는다: 상대 카드에는 지민·계획판 카드, 지민 카드에는 서준의 두 카드.
		List<CardView> board = list(team.id(), team.teamKey());
		CardView authView = find(board, authCard.id());
		assertThat(authView.overlaps()).singleElement().satisfies(o -> {
			assertThat(o.withMemberName()).isEqualTo("지민");
			assertThat(o.withCardId()).isEqualTo(webCard.id());
			assertThat(o.withCardTitle()).isEqualTo("계획판 화면");
			assertThat(o.files()).containsExactly("auth/Login.java");
		});
		assertThat(find(board, webCard.id()).overlaps()).extracting(CardView.Overlap::withCardTitle)
			.containsExactlyInAnyOrder("로그인 API 고치기", "공용 설정 정리");
		assertThat(find(board, todoCard.id()).overlaps()).isEmpty();

		// 다른 팀은 같은 경로를 바꿔도 겹치지 않고, 우리 팀 카드 기록도 늘지 않는다.
		TeamInfo.Created other = createTeam("남의팀");
		MemberInfo outsider = addMember(other, "외부인");
		String outsiderKey = issueKey(other, outsider);
		CardView otherCard = createCard(other, "남의 auth", outsider.id(), List.of("auth/**"));
		move(otherCard.id(), other.teamKey(), "IN_PROGRESS");
		String outsiderSession = "o-" + UUID.randomUUID();
		event(outsiderKey, "SessionEnd", outsiderSession, List.of("auth/Login.java"), null);
		assertThat(overlapsOf(outsiderSession, outsiderKey)).isEmpty();
		assertThat(find(list(team.id(), team.teamKey()), authCard.id()).overlaps()).hasSize(1);
		assertThat(find(list(other.id(), other.teamKey()), otherCard.id()).overlaps()).isEmpty();

		// 남의 세션 겹침은 팀 키나 다른 팀원 키로 읽을 수 없다.
		assertThat(overlapsOf(jiminSession, seojunKey)).isEmpty();
		assertThatThrownBy(() -> overlapsOf(jiminSession, team.teamKey()))
			.isInstanceOf(HttpClientErrorException.class);
	}

	@Test
	void unlinkedEmptyAndOldHookSessionsPassWithoutErrors() {
		TeamInfo.Created team = createTeam("연결없음팀");
		MemberInfo jimin = addMember(team, "지민");
		MemberInfo seojun = addMember(team, "서준");
		String jiminKey = issueKey(team, jimin);
		CardView authCard = createCard(team, "로그인 API 고치기", seojun.id(), List.of("auth/**"));
		move(authCard.id(), team.teamKey(), "IN_PROGRESS");

		// 카드 없이 연 세션은 그 세션의 팀원(지민) 기준으로 비교하고, 상대 카드에만 기록이 남는다.
		String unlinked = "u-" + UUID.randomUUID();
		event(jiminKey, "Stop", unlinked, List.of("auth/Token.java"), null);
		assertThat(overlapsOf(unlinked, jiminKey)).singleElement()
			.satisfies(o -> assertThat(o.withCardId()).isEqualTo(authCard.id()));
		assertThat(find(list(team.id(), team.teamKey()), authCard.id()).overlaps()).singleElement()
			.satisfies(o -> {
				assertThat(o.withMemberName()).isEqualTo("지민");
				assertThat(o.withCardId()).isNull();
				assertThat(o.files()).containsExactly("auth/Token.java");
			});

		// 다음 Stop에서 바뀐 파일이 비면 겹침 기록도 사라진다.
		event(jiminKey, "Stop", unlinked, List.of(), null);
		assertThat(overlapsOf(unlinked, jiminKey)).isEmpty();
		assertThat(find(list(team.id(), team.teamKey()), authCard.id()).overlaps()).isEmpty();

		// 옛 훅(changedFiles 없음)의 종료 이벤트와 기록 없는 세션 ID도 오류 없이 지나간다.
		String old = "old-" + UUID.randomUUID();
		event(jiminKey, "SessionEnd", old, null, null);
		assertThat(overlapsOf(old, jiminKey)).isEmpty();
		assertThat(overlapsOf("never-" + UUID.randomUUID(), jiminKey)).isEmpty();
	}

	@Test
	void stopHookShowsOverlapNoticeWithoutBlockingAndStaysQuietWhenServerIsDown(@TempDir Path tempDir)
			throws Exception {
		TeamInfo.Created team = createTeam("훅겹침팀");
		MemberInfo jimin = addMember(team, "지민");
		MemberInfo seojun = addMember(team, "서준");
		String jiminKey = issueKey(team, jimin);
		CardView authCard = createCard(team, "로그인 API 고치기", seojun.id(), List.of("auth/**"));
		move(authCard.id(), team.teamKey(), "IN_PROGRESS");

		Path repo = tempDir.resolve("repo");
		Files.createDirectories(repo.resolve(".teamai"));
		Files.createDirectories(repo.resolve("auth"));
		Files.writeString(repo.resolve(".teamai/local.json"), "{\"summary\":false}\n");
		Files.writeString(repo.resolve("auth/Login.java"), "class Login {}\n");
		Files.writeString(repo.resolve("README.md"), "hi\n");
		git(repo, "init", "-q");
		git(repo, "add", "auth", "README.md");
		git(repo, "-c", "user.name=t", "-c", "user.email=t@example.com", "commit", "-qm", "init");

		String sessionId = "hook-" + UUID.randomUUID();
		String server = "http://localhost:" + port;
		runSendHook(repo, server, jiminKey, "SessionStart", "{\"session_id\":\"" + sessionId + "\"}");
		Files.writeString(repo.resolve("auth/Login.java"), "class Login { int x; }\n");
		Files.writeString(repo.resolve("README.md"), "hello\n");

		String out = runSendHook(repo, server, jiminKey, "Stop", "{\"session_id\":\"" + sessionId + "\"}");
		JsonNode json = JsonMapper.shared().readTree(out);
		String message = json.path("systemMessage").asString();
		assertThat(message).contains("겹침").contains("서준").contains("로그인 API 고치기").contains("auth/Login.java")
			.doesNotContain("README.md");
		// 알림만 보여 주고 에이전트를 막거나 계속시키지 않는다.
		assertThat(json.has("decision")).isFalse();
		assertThat(json.has("continue")).isFalse();
		assertThat(json.has("hookSpecificOutput")).isFalse();

		// 겹침이 없으면 아무것도 출력하지 않는다.
		Files.writeString(repo.resolve("auth/Login.java"), "class Login {}\n");
		assertThat(runSendHook(repo, server, jiminKey, "Stop", "{\"session_id\":\"" + sessionId + "\"}"))
			.isEmpty();

		// 서버가 꺼져 있으면 경고 없이 끝난다.
		Files.writeString(repo.resolve("auth/Login.java"), "class Login { int y; }\n");
		int closedPort;
		try (ServerSocket ss = new ServerSocket(0)) {
			closedPort = ss.getLocalPort();
		}
		assertThat(runSendHook(repo, "http://127.0.0.1:" + closedPort, jiminKey, "SessionEnd",
				"{\"session_id\":\"" + sessionId + "\",\"reason\":\"exit\"}"))
			.isEmpty();
	}

	private static CardView find(List<CardView> cards, UUID id) {
		return cards.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
	}

	private TeamInfo.Created createTeam(String name) {
		return post("/api/teams", null, Map.of("name", name + "-" + UUID.randomUUID()), TeamInfo.Created.class);
	}

	private MemberInfo addMember(TeamInfo.Created team, String name) {
		return post("/api/teams/" + team.id() + "/members", team.teamKey(), Map.of("name", name, "agent", "claude-code"),
				MemberInfo.class);
	}

	private CardView createCard(TeamInfo.Created team, String title, UUID assigneeId, List<String> scope) {
		return post("/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", title, "assigneeId", assigneeId, "fileScope", scope), CardView.class);
	}

	private void event(String key, String type, String sessionId, List<String> changedFiles, UUID cardId) {
		post("/v1/events", key, new IncomingEvent("e-" + UUID.randomUUID(), type, "claude-code", sessionId,
				Instant.now(), null, null, null, null, null, null, null, changedFiles,
				cardId == null ? null : cardId.toString()), Map.class);
	}

	private List<CardView.Overlap> overlapsOf(String sessionId, String key) {
		return http.get()
			.uri("/v1/sessions/{id}/overlaps", sessionId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {
			});
	}

	private static void git(Path dir, String... args) throws IOException, InterruptedException {
		List<String> cmd = new java.util.ArrayList<>(List.of("git"));
		cmd.addAll(List.of(args));
		Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
		p.getInputStream().readAllBytes();
		assertThat(p.waitFor(10, TimeUnit.SECONDS)).isTrue();
		assertThat(p.exitValue()).isZero();
	}

	private String runSendHook(Path projectDir, String serverUrl, String memberKey, String eventName, String stdinJson)
			throws IOException, InterruptedException {
		return runSendHook(projectDir, serverUrl, memberKey, eventName, stdinJson, Map.of());
	}

	private String issueKey(TeamInfo.Created team, MemberInfo member) {
		return post("/api/teams/" + team.id() + "/members/" + member.id() + "/keys", team.teamKey(), null,
				TeamInfo.IssuedKey.class)
			.key();
	}

	private CardView move(UUID cardId, String key, String status) {
		return http.patch()
			.uri("/api/cards/{id}/status", cardId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("status", status))
			.retrieve()
			.body(CardView.class);
	}

	private CardView getCard(UUID cardId, String key) {
		return http.get()
			.uri("/api/cards/{id}", cardId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve()
			.body(CardView.class);
	}

	private List<CardView> list(UUID teamId, String key) {
		return http.get()
			.uri("/api/teams/{id}/cards", teamId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {
			});
	}

	private <T> T post(String path, String key, Object body, Class<T> type) {
		var spec = http.post().uri(path).contentType(MediaType.APPLICATION_JSON);
		if (key != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		}
		if (body != null) {
			spec = spec.body(body);
		}
		return spec.retrieve().body(type);
	}

	private String runSendHook(Path projectDir, String serverUrl, String memberKey, String eventName, String stdinJson,
			Map<String, String> extraEnv) throws IOException, InterruptedException {
		Path sendScript = Files.exists(Path.of(".teamai/hooks/send.sh"))
				? Path.of(".teamai/hooks/send.sh").toAbsolutePath().normalize()
				: Path.of("../.teamai/hooks/send.sh").toAbsolutePath().normalize();
		ProcessBuilder pb = new ProcessBuilder("bash", sendScript.toString(), eventName);
		pb.directory(projectDir.toFile());
		pb.environment().remove("TEAMAI_SUMMARY");
		pb.environment().remove("TEAMAI_CARD");
		pb.environment().put("CLAUDE_PROJECT_DIR", projectDir.toAbsolutePath().toString());
		pb.environment().put("TEAMAI_URL", serverUrl);
		pb.environment().put("TEAMAI_KEY", memberKey);
		pb.environment().putAll(extraEnv);
		Process process = pb.start();
		try (OutputStream os = process.getOutputStream()) {
			os.write(stdinJson.getBytes(StandardCharsets.UTF_8));
		}
		byte[] stdoutBytes = process.getInputStream().readAllBytes();
		boolean finished = process.waitFor(10, TimeUnit.SECONDS);
		assertThat(finished).isTrue();
		assertThat(process.exitValue()).isZero();
		return new String(stdoutBytes, StandardCharsets.UTF_8).strip();
	}

}
