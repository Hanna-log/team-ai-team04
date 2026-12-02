package dev.teamai;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import dev.teamai.board.CardView;
import dev.teamai.home.HomeView;
import dev.teamai.ingest.IncomingEvent;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/** ui/02 홈 되돌리기: '받기'(인수인계)와 '알고 진행'(겹침)을 잠깐 동안 취소한다. 본인만, 다른 팀 불가, 시간 제한. */
@Import({ TestcontainersConfiguration.class, HomeUndoIntegrationTest.ClockConfig.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HomeUndoIntegrationTest {

	static class MovableClock extends Clock {

		volatile Instant now = Instant.now();

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}

	}

	@TestConfiguration
	static class ClockConfig {

		@Bean
		MovableClock movableClock() {
			return new MovableClock();
		}

	}

	@LocalServerPort
	int port;

	@Autowired
	MovableClock clock;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
		clock.now = Instant.now();
	}

	@Test
	void takenHandoffCanBeUndoneByOwnerOnlyWithinTheWindow() {
		TeamInfo.Created team = createTeam("받기되돌림팀");
		MemberInfo doyun = addMember(team, "이도윤");
		MemberInfo seojun = addMember(team, "서준");
		String doyunKey = issueKey(team, doyun);
		String seojunKey = issueKey(team, seojun);
		CardView card = createCard(team, "목록 고치기", doyun.id());
		String s = "s-" + UUID.randomUUID();
		event(doyunKey, "SessionStart", s, null, card.id());
		event(doyunKey, "SessionEnd", s, null, null);
		call(HttpMethod.PATCH, "/api/cards/" + card.id() + "/assignee", team.teamKey(),
				Map.of("assigneeId", seojun.id()), CardView.class);
		HomeView.InboxItem handoff = home(team, seojunKey).inbox()
			.stream()
			.filter(i -> i.kind().equals(HomeView.HANDOFF))
			.findFirst()
			.orElseThrow();
		String done = "/api/teams/" + team.id() + "/home/done";
		Map<String, String> body = Map.of("key", handoff.key());

		assertThat(status(HttpMethod.POST, done, seojunKey, body)).isEqualTo(204);
		assertThat(home(team, seojunKey).inbox()).isEmpty();

		// 다른 팀원·팀 키·다른 팀은 취소할 수 없다.
		TeamInfo.Created other = createTeam("남의팀");
		String otherKey = issueKey(other, addMember(other, "외부인"));
		assertThat(status(HttpMethod.POST, done + "/undo", doyunKey, body)).isEqualTo(404);
		assertThat(status(HttpMethod.POST, done + "/undo", team.teamKey(), body)).isEqualTo(403);
		assertThat(status(HttpMethod.POST, done + "/undo", otherKey, body)).isIn(403, 404);
		assertThat(status(HttpMethod.POST, done + "/undo", other.teamKey(), body)).isIn(403, 404);
		assertThat(home(team, seojunKey).inbox()).isEmpty();

		// 본인은 바로 되돌리면 다시 나에게 온 것에 보인다.
		assertThat(status(HttpMethod.POST, done + "/undo", seojunKey, body)).isEqualTo(204);
		assertThat(home(team, seojunKey).inbox()).extracting(HomeView.InboxItem::kind)
			.containsExactly(HomeView.HANDOFF);

		// 시간이 지나면 되돌릴 수 없다.
		assertThat(status(HttpMethod.POST, done, seojunKey, body)).isEqualTo(204);
		clock.now = clock.now.plus(Duration.ofMinutes(2));
		assertThat(status(HttpMethod.POST, done + "/undo", seojunKey, body)).isEqualTo(409);
		assertThat(home(team, seojunKey).inbox()).isEmpty();
	}

	@Test
	void continuedOverlapCanBeUndoneByOwnerOnlyWithinTheWindow() {
		TeamInfo.Created team = createTeam("알고진행되돌림팀");
		MemberInfo yejun = addMember(team, "김예준");
		MemberInfo harin = addMember(team, "최하린");
		String yejunKey = issueKey(team, yejun);
		String harinKey = issueKey(team, harin);
		CardView mine = createCard(team, "쿠키 로그인", yejun.id());
		CardView theirs = createCard(team, "보안 설정", harin.id());
		String s = "s-" + UUID.randomUUID();
		event(yejunKey, "SessionStart", s, null, mine.id());
		event(yejunKey, "Stop", s, List.of("config/SecurityConfig.java"), null);
		String h = "s-" + UUID.randomUUID();
		event(harinKey, "SessionStart", h, null, theirs.id());
		event(harinKey, "Stop", h, List.of("config/SecurityConfig.java"), null);
		assertThat(home(team, yejunKey).overlaps()).hasSize(1);

		String cont = "/api/teams/" + team.id() + "/home/overlaps/continue";
		Map<?, ?> recorded = call(HttpMethod.POST, cont, yejunKey, Map.of("path", "config/SecurityConfig.java"),
				Map.class);
		assertThat(recorded.get("recorded")).isEqualTo(2);
		List<?> undoIds = (List<?>) recorded.get("undoIds");
		assertThat(undoIds).hasSize(2);
		assertThat(home(team, yejunKey).overlaps()).isEmpty();
		Map<String, Object> undo = Map.of("undoIds", undoIds);

		// 상대 팀원·팀 키·다른 팀은 취소할 수 없다.
		TeamInfo.Created other = createTeam("남의팀");
		String otherKey = issueKey(other, addMember(other, "외부인"));
		assertThat(status(HttpMethod.POST, cont + "/undo", harinKey, undo)).isEqualTo(404);
		assertThat(status(HttpMethod.POST, cont + "/undo", team.teamKey(), undo)).isEqualTo(403);
		assertThat(status(HttpMethod.POST, cont + "/undo", otherKey, undo)).isIn(403, 404);
		assertThat(status(HttpMethod.POST, "/api/teams/" + other.id() + "/home/overlaps/continue/undo", otherKey,
				undo)).isEqualTo(404);
		assertThat(activityCount(mine)).isEqualTo(1);

		// 본인이 바로 되돌리면 카드 활동에서 빠지고 겹침 한 줄이 다시 보인다.
		assertThat(status(HttpMethod.POST, cont + "/undo", yejunKey, undo)).isEqualTo(204);
		assertThat(activityCount(mine)).isZero();
		assertThat(activityCount(theirs)).isZero();
		assertThat(home(team, yejunKey).overlaps()).hasSize(1);

		// 시간이 지나면 되돌릴 수 없다.
		Map<?, ?> again = call(HttpMethod.POST, cont, yejunKey, Map.of("path", "config/SecurityConfig.java"),
				Map.class);
		clock.now = clock.now.plus(Duration.ofMinutes(2));
		assertThat(status(HttpMethod.POST, cont + "/undo", yejunKey, Map.of("undoIds", again.get("undoIds"))))
			.isEqualTo(409);
		assertThat(activityCount(mine)).isEqualTo(1);
	}

	// ---- 도움 ----

	private long activityCount(CardView card) {
		CardView c = call(HttpMethod.GET, "/api/cards/" + card.id(), null, null, CardView.class, card);
		return c.activities().stream().filter(a -> "OVERLAP_CONTINUED".equals(a.kind())).count();
	}

	private HomeView home(TeamInfo.Created team, String key) {
		return call(HttpMethod.GET, "/api/teams/" + team.id() + "/home", key, null, HomeView.class);
	}

	private void event(String key, String type, String sessionId, List<String> changedFiles, UUID cardId) {
		call(HttpMethod.POST, "/v1/events", key, new IncomingEvent("e-" + UUID.randomUUID(), type, "claude-code",
				sessionId, clock.now, null, null, null, null, null, null, null, changedFiles,
				cardId == null ? null : cardId.toString()), Map.class);
	}

	private TeamInfo.Created createTeam(String name) {
		TeamInfo.Created t = call(HttpMethod.POST, "/api/teams", null, Map.of("name", name + "-" + UUID.randomUUID()),
				TeamInfo.Created.class);
		teamKeys.put(t.id(), t.teamKey());
		return t;
	}

	private final Map<UUID, String> teamKeys = new java.util.concurrent.ConcurrentHashMap<>();

	private MemberInfo addMember(TeamInfo.Created team, String name) {
		return call(HttpMethod.POST, "/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", name, "agent", "claude-code"), MemberInfo.class);
	}

	private String issueKey(TeamInfo.Created team, MemberInfo member) {
		return call(HttpMethod.POST, "/api/teams/" + team.id() + "/members/" + member.id() + "/keys", team.teamKey(),
				null, TeamInfo.IssuedKey.class)
			.key();
	}

	private CardView createCard(TeamInfo.Created team, String title, UUID assigneeId) {
		CardView card = call(HttpMethod.POST, "/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", title, "assigneeId", assigneeId, "fileScope", List.of()), CardView.class);
		call(HttpMethod.PATCH, "/api/cards/" + card.id() + "/status", team.teamKey(), Map.of("status", "IN_PROGRESS"),
				CardView.class);
		return card;
	}

	private int status(HttpMethod method, String path, String key, Object body) {
		var spec = http.method(method).uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		if (body != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		return spec.exchange((req, res) -> res.getStatusCode().value());
	}

	private <T> T call(HttpMethod method, String path, String key, Object body, Class<T> type) {
		var spec = http.method(method).uri(path);
		if (key != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
		}
		if (body != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		return spec.retrieve().body(type);
	}

	/** 카드 조회는 그 카드 팀의 팀 키로 한다. */
	private <T> T call(HttpMethod method, String path, String key, Object body, Class<T> type, CardView card) {
		return call(method, path, teamKeys.get(card.teamId()), body, type);
	}

}
