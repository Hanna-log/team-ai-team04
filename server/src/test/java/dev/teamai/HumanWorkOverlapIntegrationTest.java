package dev.teamai;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

/** 사람 작업(로컬 git 훅이 보낸 직접 작업 파일)이 작업 전 겹침 목록과 세션 끝 겹침 계산에 들어가는지. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HumanWorkOverlapIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void recentHumanWorkOfOtherMembersInSameTeamIsInWatchListMarkedAsHumanWork() {
		TeamInfo.Created team = createTeam("직접팀");
		MemberInfo jimin = addMember(team, "지민");
		MemberInfo seojun = addMember(team, "서준");
		MemberInfo old = addMember(team, "오래된");
		String jiminKey = issueKey(team, jimin);
		String seojunKey = issueKey(team, seojun);
		humanWork(seojunKey, Instant.now().minusSeconds(60), List.of("server/Old.java"));
		humanWork(seojunKey, Instant.now(), List.of("auth/Login.java", "README.md"));
		// 아웃박스에서 늦게 재전송된 옛 스냅숏은 새 것을 덮지 않는다.
		humanWork(seojunKey, Instant.now().minusSeconds(30), List.of("server/Older.java"));
		humanWork(issueKey(team, old), Instant.now().minus(Duration.ofHours(25)), List.of("auth/Login.java"));
		humanWork(jiminKey, Instant.now(), List.of("web/Mine.tsx"));

		TeamInfo.Created other = createTeam("남의팀");
		MemberInfo outsider = addMember(other, "외부인");
		humanWork(issueKey(other, outsider), Instant.now(), List.of("auth/Login.java"));

		List<CardView.WatchCard> watch = watchOf(jiminKey);
		assertThat(watch).singleElement().satisfies(w -> {
			assertThat(w.humanWork()).isTrue();
			assertThat(w.cardId()).isNull();
			assertThat(w.memberName()).isEqualTo("서준");
			assertThat(w.fileScope()).isEmpty();
			assertThat(w.changedFiles()).containsExactly("README.md", "auth/Login.java");
		});
	}

	@Test
	void humanWorkFilesAlreadySentByCardSessionAreNotListedTwice() {
		TeamInfo.Created team = createTeam("중복팀");
		MemberInfo jimin = addMember(team, "지민");
		MemberInfo seojun = addMember(team, "서준");
		String jiminKey = issueKey(team, jimin);
		String seojunKey = issueKey(team, seojun);
		CardView card = createCard(team, "로그인", seojun.id(), List.of("docs/**"));
		move(card.id(), team.teamKey(), "IN_PROGRESS");
		String s = "s-" + UUID.randomUUID();
		event(seojunKey, "SessionStart", s, null, card.id());
		event(seojunKey, "Stop", s, List.of("auth/Login.java"), null);
		humanWork(seojunKey, Instant.now(), List.of("auth/Login.java", "auth/Token.java"));

		List<CardView.WatchCard> watch = watchOf(jiminKey);
		assertThat(watch).hasSize(2);
		assertThat(watch).filteredOn(CardView.WatchCard::humanWork)
			.singleElement()
			.satisfies(w -> assertThat(w.changedFiles()).containsExactly("auth/Token.java"));
	}

	@Test
	void sessionEndOverlapIncludesRecentHumanWorkButNotStaleOrOtherTeam() {
		TeamInfo.Created team = createTeam("끝팀");
		MemberInfo jimin = addMember(team, "지민");
		MemberInfo seojun = addMember(team, "서준");
		MemberInfo old = addMember(team, "오래된");
		String jiminKey = issueKey(team, jimin);
		humanWork(issueKey(team, seojun), Instant.now(), List.of("auth/Login.java"));
		humanWork(issueKey(team, old), Instant.now().minus(Duration.ofDays(2)), List.of("auth/Login.java"));
		TeamInfo.Created other = createTeam("남의팀");
		humanWork(issueKey(other, addMember(other, "외부인")), Instant.now(), List.of("auth/Login.java"));
		CardView mine = createCard(team, "계획판 화면", jimin.id(), List.of("web/**"));
		move(mine.id(), team.teamKey(), "IN_PROGRESS");

		String s = "j-" + UUID.randomUUID();
		event(jiminKey, "SessionStart", s, null, mine.id());
		event(jiminKey, "Stop", s, List.of("auth/Login.java", "web/App.tsx"), null);

		List<CardView.Overlap> overlaps = http.get()
			.uri("/v1/sessions/{id}/overlaps", s)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + jiminKey)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {
			});
		assertThat(overlaps).singleElement().satisfies(o -> {
			assertThat(o.humanWork()).isTrue();
			assertThat(o.withMemberName()).isEqualTo("서준");
			assertThat(o.withCardId()).isNull();
			assertThat(o.files()).containsExactly("auth/Login.java");
		});
		CardView board = list(team.id(), team.teamKey()).stream()
			.filter(c -> c.id().equals(mine.id()))
			.findFirst()
			.orElseThrow();
		assertThat(board.overlaps()).singleElement().satisfies(o -> {
			assertThat(o.humanWork()).isTrue();
			assertThat(o.withMemberName()).isEqualTo("서준");
		});

		// 다시 끝나 겹침이 사라지면 기록도 지운다.
		event(jiminKey, "Stop", s, List.of("web/App.tsx"), null);
		assertThat(list(team.id(), team.teamKey()).getFirst().overlaps()).isEmpty();
	}

	private void humanWork(String key, Instant at, List<String> files) {
		post("/v1/events", key, new IncomingEvent("h-" + UUID.randomUUID(), "HumanWork", "git", "git-human", at, null,
				null, null, null, null, null, null, files), Map.class);
	}

	private void event(String key, String type, String sessionId, List<String> changedFiles, UUID cardId) {
		post("/v1/events", key, new IncomingEvent("e-" + UUID.randomUUID(), type, "claude-code", sessionId,
				Instant.now(), null, null, null, null, null, null, null, changedFiles,
				cardId == null ? null : cardId.toString()), Map.class);
	}

	private List<CardView.WatchCard> watchOf(String key) {
		return http.get()
			.uri("/v1/overlap-watch")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {
			});
	}

	private TeamInfo.Created createTeam(String name) {
		return post("/api/teams", null, Map.of("name", name + "-" + UUID.randomUUID()), TeamInfo.Created.class);
	}

	private MemberInfo addMember(TeamInfo.Created team, String name) {
		return post("/api/teams/" + team.id() + "/members", team.teamKey(), Map.of("name", name, "agent", "claude-code"),
				MemberInfo.class);
	}

	private String issueKey(TeamInfo.Created team, MemberInfo member) {
		return post("/api/teams/" + team.id() + "/members/" + member.id() + "/keys", team.teamKey(), null,
				TeamInfo.IssuedKey.class)
			.key();
	}

	private CardView createCard(TeamInfo.Created team, String title, UUID assigneeId, List<String> scope) {
		return post("/api/teams/" + team.id() + "/cards", team.teamKey(),
				Map.of("title", title, "assigneeId", assigneeId, "fileScope", scope), CardView.class);
	}

	private void move(UUID cardId, String key, String status) {
		http.patch()
			.uri("/api/cards/{id}/status", cardId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("status", status))
			.retrieve()
			.toBodilessEntity();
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

}
