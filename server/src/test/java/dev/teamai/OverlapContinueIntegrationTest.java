package dev.teamai;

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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 작업 전 겹침 경고: 훅이 받아 두는 검사 목록과, 경고 뒤 계속하기가 카드 활동 기록에 남는지. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OverlapContinueIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void watchListShowsOtherMembersInProgressCardsWithScopeAndChangedFilesOfSameTeamOnly() {
		TeamInfo.Created team = createTeam("목록팀");
		MemberInfo jimin = addMember(team, "지민");
		MemberInfo seojun = addMember(team, "서준");
		String jiminKey = issueKey(team, jimin);
		String seojunKey = issueKey(team, seojun);
		CardView authCard = createCard(team, "로그인 API 고치기", seojun.id(), List.of("auth/**"));
		CardView mine = createCard(team, "계획판 화면", jimin.id(), List.of("web/**"));
		CardView todo = createCard(team, "아직 할 일", seojun.id(), List.of("docs/**"));
		move(authCard.id(), team.teamKey(), "IN_PROGRESS");
		move(mine.id(), team.teamKey(), "IN_PROGRESS");

		String seojunSession = "s-" + UUID.randomUUID();
		event(seojunKey, "SessionStart", seojunSession, null, null, authCard.id(), null);
		event(seojunKey, "Stop", seojunSession, null, List.of("server/Config.java"), null, null);

		TeamInfo.Created other = createTeam("남의팀");
		MemberInfo outsider = addMember(other, "외부인");
		CardView otherCard = createCard(other, "남의 auth", outsider.id(), List.of("auth/**"));
		move(otherCard.id(), other.teamKey(), "IN_PROGRESS");

		List<CardView.WatchCard> watch = watchOf(jiminKey);
		assertThat(watch).singleElement().satisfies(w -> {
			assertThat(w.cardId()).isEqualTo(authCard.id());
			assertThat(w.title()).isEqualTo("로그인 API 고치기");
			assertThat(w.memberName()).isEqualTo("서준");
			assertThat(w.fileScope()).containsExactly("auth/**");
			assertThat(w.changedFiles()).containsExactly("server/Config.java");
		});
		assertThat(watch).extracting(CardView.WatchCard::cardId).doesNotContain(mine.id(), todo.id(), otherCard.id());
		assertThatThrownBy(() -> watchOf(team.teamKey())).isInstanceOf(HttpClientErrorException.class);
	}

	@Test
	void continuingAfterWarningIsRecordedOnBothCardsAndOtherTeamCardsAreIgnored() {
		TeamInfo.Created team = createTeam("계속팀");
		MemberInfo jimin = addMember(team, "지민");
		MemberInfo seojun = addMember(team, "서준");
		String jiminKey = issueKey(team, jimin);
		CardView authCard = createCard(team, "로그인 API 고치기", seojun.id(), List.of("auth/**"));
		CardView mine = createCard(team, "계획판 화면", jimin.id(), List.of("web/**"));
		move(authCard.id(), team.teamKey(), "IN_PROGRESS");
		move(mine.id(), team.teamKey(), "IN_PROGRESS");

		TeamInfo.Created other = createTeam("남의팀");
		MemberInfo outsider = addMember(other, "외부인");
		CardView otherCard = createCard(other, "남의 auth", outsider.id(), List.of("auth/**"));

		String session = "j-" + UUID.randomUUID();
		event(jiminKey, "SessionStart", session, null, null, mine.id(), null);
		event(jiminKey, "PostToolUse", session, "auth/Login.java", null, null,
				List.of(authCard.id().toString(), otherCard.id().toString(), "not-a-uuid"));

		List<CardView> board = list(team.id(), team.teamKey());
		assertThat(find(board, authCard.id()).activities()).singleElement().satisfies(a -> {
			assertThat(a.kind()).isEqualTo("OVERLAP_CONTINUED");
			assertThat(a.memberName()).isEqualTo("지민");
			assertThat(a.withCardId()).isEqualTo(mine.id());
			assertThat(a.withCardTitle()).isEqualTo("계획판 화면");
			assertThat(a.filePath()).isEqualTo("auth/Login.java");
			assertThat(a.occurredAt()).isNotNull();
		});
		assertThat(find(board, mine.id()).activities()).singleElement().satisfies(a -> {
			assertThat(a.memberName()).isEqualTo("지민");
			assertThat(a.withCardId()).isEqualTo(authCard.id());
			assertThat(a.withMemberName()).isEqualTo("서준");
			assertThat(a.filePath()).isEqualTo("auth/Login.java");
		});
		assertThat(list(other.id(), other.teamKey()).getFirst().activities()).isEmpty();

		// 옛 훅(overlapContinuedCards 없음)의 PostToolUse도 그대로 받아지고 기록이 늘지 않는다.
		event(jiminKey, "PostToolUse", session, "auth/Token.java", null, null, null);
		assertThat(find(list(team.id(), team.teamKey()), authCard.id()).activities()).hasSize(1);
	}

	private static CardView find(List<CardView> cards, UUID id) {
		return cards.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
	}

	private void event(String key, String type, String sessionId, String filePath, List<String> changedFiles,
			UUID cardId, List<String> continued) {
		post("/v1/events", key,
				new IncomingEvent("e-" + UUID.randomUUID(), type, "claude-code", sessionId, Instant.now(),
						filePath == null ? null : "Edit", filePath, null, null, null, null, null, changedFiles,
						cardId == null ? null : cardId.toString(), continued),
				Map.class);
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
