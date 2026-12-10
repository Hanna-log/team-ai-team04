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
import dev.teamai.session.SessionViews;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 카드 지우기, 내 세션 요약 고치기와 편집 이력, 훅이 이어 붙일 이전 요약 읽기. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CardDeleteAndSummaryEditIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void deletingCardRemovesItsRecordsButKeepsSessionsUnlinked() {
		TeamInfo.Created team = team("지우기팀");
		MemberInfo jimin = member(team, "지민");
		String jiminKey = issueKey(team, jimin);
		CardView card = post("/api/teams/" + team.id() + "/cards", jiminKey,
				Map.of("title", "잘못 만든 카드", "assigneeId", jimin.id()), CardView.class);
		CardView other = post("/api/teams/" + team.id() + "/cards", jiminKey, Map.of("title", "남는 카드"),
				CardView.class);
		post("/api/cards/" + card.id() + "/comments", jiminKey, Map.of("body", "이건 지울 카드"), Map.class);
		patch("/api/cards/" + card.id() + "/status", jiminKey, Map.of("status", "IN_PROGRESS"), CardView.class);
		String sid = "del-" + UUID.randomUUID();
		event(jiminKey, new IncomingEvent("e1-" + sid, "SessionStart", "claude-code", sid, Instant.now(), null, null,
				null, null, "startup", null, null, null, card.id().toString()));
		post("/v1/sessions/" + sid + "/summary", jiminKey, Map.of("summary", "로그인 고침"), Map.class);

		// 만든 사람이 아닌 팀원은 못 고치고 못 지운다.
		MemberInfo seo = member(team, "서연");
		String seoKey = issueKey(team, seo);
		assertThat(card.createdBy()).isEqualTo(jimin.id());
		assertThatThrownBy(() -> patch("/api/cards/" + card.id(), seoKey, Map.of("title", "남이 고침"), CardView.class))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> patch("/api/cards/" + card.id(), jiminKey, Map.of("title", "  "), CardView.class))
			.isInstanceOf(HttpClientErrorException.BadRequest.class);
		CardView renamed = patch("/api/cards/" + card.id(), jiminKey,
				Map.of("title", " 고친 제목 ", "description", "고친 설명"), CardView.class);
		assertThat(renamed.title()).isEqualTo("고친 제목");
		assertThat(renamed.description()).isEqualTo("고친 설명");
		CardView cleared = patch("/api/cards/" + card.id(), jiminKey, Map.of("title", "잘못 만든 카드"), CardView.class);
		assertThat(cleared.description()).isNull();
		assertThatThrownBy(() -> delete("/api/cards/" + card.id(), seoKey))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);

		delete("/api/cards/" + card.id(), jiminKey);

		assertThatThrownBy(() -> get("/api/cards/" + card.id(), jiminKey, CardView.class))
			.isInstanceOf(HttpClientErrorException.NotFound.class);
		List<CardView> left = get("/api/teams/" + team.id() + "/cards", jiminKey, new ParameterizedTypeReference<>() {
		});
		assertThat(left).extracting(CardView::id).containsExactly(other.id());
		SessionViews.Item session = get("/v1/sessions/" + sid + "/summary", jiminKey, SessionViews.Item.class);
		assertThat(session.cardId()).isNull();
		assertThat(session.summary()).isEqualTo("로그인 고침");
		List<Map<String, Object>> audit = get("/api/teams/" + team.id() + "/audit?action=CARD_DELETED", team.teamKey(),
				new ParameterizedTypeReference<>() {
				});
		assertThat(audit).singleElement().satisfies(a -> {
			assertThat(a.get("actorName")).isEqualTo("지민");
			assertThat(a.get("target")).isEqualTo("#" + card.number());
			assertThat(a.get("detail")).isEqualTo("잘못 만든 카드");
		});

		// 팀 키로 만든 카드는 만든 팀원이 없어 개인 키로는 못 지운다.
		CardView byTeam = post("/api/teams/" + team.id() + "/cards", team.teamKey(), Map.of("title", "팀 키 카드"),
				CardView.class);
		assertThat(byTeam.createdBy()).isNull();
		assertThat(patch("/api/cards/" + byTeam.id(), team.teamKey(), Map.of("title", "팀 키로 고침"), CardView.class)
			.title()).isEqualTo("팀 키로 고침");
		assertThatThrownBy(() -> delete("/api/cards/" + byTeam.id(), jiminKey))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		delete("/api/cards/" + byTeam.id(), team.teamKey());

		// 팀 키로는 남이 만든 카드도 지울 수 있고, 다른 팀 키로는 못 지운다.
		TeamInfo.Created outsider = team("남의팀");
		assertThatThrownBy(() -> delete("/api/cards/" + other.id(), outsider.teamKey()))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		delete("/api/cards/" + other.id(), team.teamKey());
		assertThat(get("/api/teams/" + team.id() + "/cards", jiminKey, new ParameterizedTypeReference<List<CardView>>() {
		})).isEmpty();
	}

	@Test
	void ownerEditsSummaryWithHistoryAndHookReadsEditedSummary() {
		TeamInfo.Created team = team("요약팀");
		MemberInfo jimin = member(team, "지민");
		MemberInfo seojun = member(team, "서준");
		String jiminKey = issueKey(team, jimin);
		String seojunKey = issueKey(team, seojun);
		String sid = "edit-" + UUID.randomUUID() + "@feat:auth-165-token";
		event(jiminKey, new IncomingEvent("e1-" + sid, "SessionStart", "claude-code", sid, Instant.now(), null, null,
				null, null, "startup", null, null, null, null));
		SessionViews.Item saved = post("/v1/sessions/" + sid + "/summary", jiminKey,
				Map.of("structured", Map.of("headline", "토큰 재발급 추가", "status", "in_progress", "remaining",
						List.of("만료 알림"))),
				SessionViews.Item.class);

		// 남의 요약과 팀 키로는 못 고친다.
		Map<String, Object> change = Map.of("structured",
				Map.of("headline", "토큰 재발급·만료 알림 추가", "status", "done", "done", List.of("만료 알림 추가")));
		assertThatThrownBy(() -> patch("/api/sessions/" + saved.id() + "/summary", seojunKey, change, Map.class))
			.isInstanceOf(HttpClientErrorException.Forbidden.class);
		assertThatThrownBy(() -> patch("/api/sessions/" + saved.id() + "/summary", team.teamKey(), change, Map.class))
			.isInstanceOf(HttpClientErrorException.class);

		SessionViews.Item edited = patch("/api/sessions/" + saved.id() + "/summary", jiminKey, change,
				SessionViews.Item.class);
		assertThat(edited.structured().headline()).isEqualTo("토큰 재발급·만료 알림 추가");
		assertThat(edited.structured().remaining()).isEmpty();

		// 편집 이력: 고치기 전·후, 누가 고쳤는지. 팀원 누구나 읽는다.
		List<SessionViews.SummaryEdit> edits = get("/api/sessions/" + saved.id() + "/summary-edits", seojunKey,
				new ParameterizedTypeReference<>() {
				});
		assertThat(edits).singleElement().satisfies(e -> {
			assertThat(e.memberName()).isEqualTo("지민");
			assertThat(e.before().structured().headline()).isEqualTo("토큰 재발급 추가");
			assertThat(e.before().structured().remaining()).containsExactly("만료 알림");
			assertThat(e.after().structured().headline()).isEqualTo("토큰 재발급·만료 알림 추가");
		});

		// 훅은 고친 요약을 이전 요약으로 읽는다(<ID>@<브랜치> 세션 ID 그대로). 남의 키로는 못 읽는다.
		SessionViews.Item forHook = get("/v1/sessions/" + sid + "/summary", jiminKey, SessionViews.Item.class);
		assertThat(forHook.structured().headline()).isEqualTo("토큰 재발급·만료 알림 추가");
		assertThatThrownBy(() -> get("/v1/sessions/" + sid + "/summary", seojunKey, SessionViews.Item.class))
			.isInstanceOf(HttpClientErrorException.NotFound.class);

		List<Map<String, Object>> audit = get("/api/teams/" + team.id() + "/audit?action=SUMMARY_EDITED",
				team.teamKey(), new ParameterizedTypeReference<>() {
				});
		assertThat(audit).singleElement().satisfies(a -> assertThat(a.get("actorName")).isEqualTo("지민"));
	}

	private TeamInfo.Created team(String name) {
		return post("/api/teams", null, Map.of("name", name + "-" + UUID.randomUUID()), TeamInfo.Created.class);
	}

	private MemberInfo member(TeamInfo.Created team, String name) {
		return post("/api/teams/" + team.id() + "/members", team.teamKey(), Map.of("name", name, "agent", "claude-code"),
				MemberInfo.class);
	}

	private String issueKey(TeamInfo.Created team, MemberInfo member) {
		return post("/api/teams/" + team.id() + "/members/" + member.id() + "/keys", team.teamKey(), null,
				TeamInfo.IssuedKey.class)
			.key();
	}

	private void event(String key, IncomingEvent e) {
		post("/v1/events", key, e, Map.class);
	}

	private <T> T get(String path, String key, Class<T> type) {
		return http.get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + key).retrieve().body(type);
	}

	private <T> T get(String path, String key, ParameterizedTypeReference<T> type) {
		return http.get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + key).retrieve().body(type);
	}

	private void delete(String path, String key) {
		http.delete().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + key).retrieve().toBodilessEntity();
	}

	private <T> T patch(String path, String key, Object body, Class<T> type) {
		return http.patch()
			.uri(path)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.retrieve()
			.body(type);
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
