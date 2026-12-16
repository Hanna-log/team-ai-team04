package dev.teamai;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/** 활동 시각 공개 단위: 고른 팀원의 세션 시각을 다른 팀원·팀 키에는 그 단위로 묶어 보이고, 본인에게는 분 단위 그대로 보인다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ActivityUnitIntegrationTest {

	@LocalServerPort
	int port;

	RestClient http;

	@BeforeEach
	void setUp() {
		http = RestClient.builder().baseUrl("http://localhost:" + port).build();
	}

	@Test
	void othersSeeTimesInChosenUnitOwnerSeesMinutes() {
		TeamInfo.Created team = createTeam();
		String yejunKey = memberKey(team, "김예준");
		String jiminKey = memberKey(team, "박지민");

		// 기본값은 분 단위(원래 방식).
		assertThat(call(HttpMethod.GET, "/api/me/models", yejunKey, null).body().get("activityUnit")).isEqualTo("minute");

		// 한국 시간 15:07 시작, 15:12 질문, 15:40 도구, 16:05 답변 끝.
		String sid = "s-" + UUID.randomUUID();
		event(yejunKey, sid, "SessionStart", "2026-12-10T06:07:00Z", null);
		event(yejunKey, sid, "UserPromptSubmit", "2026-12-10T06:12:00Z", null);
		event(yejunKey, sid, "PostToolUse", "2026-12-10T06:40:00Z", "Bash");
		event(yejunKey, sid, "Stop", "2026-12-10T07:05:00Z", null);

		// 고르기 전에는 다른 팀원에게도 분 단위.
		assertThat(session(jiminKey, team).get("startedAt")).isEqualTo("2026-12-10T06:07:00Z");
		// 이벤트 타임라인은 단위와 상관없이 세션 주인만 본다(다른 팀원·팀 키는 빈 목록).
		Object pk = session(jiminKey, team).get("id");
		assertThat((List<?>) call(HttpMethod.GET, "/api/sessions/" + pk, jiminKey, null).body().get("events")).isEmpty();
		assertThat((List<?>) call(HttpMethod.GET, "/api/sessions/" + pk, team.teamKey(), null).body().get("events")).isEmpty();
		assertThat((List<?>) call(HttpMethod.GET, "/api/sessions/" + pk, yejunKey, null).body().get("events")).hasSize(4);

		// 대신 다른 팀원·팀 키는 시각 없는 작업 흐름을 본다: 대화 1번(질문만, Bash는 고친 파일 아님).
		for (String viewer : List.of(jiminKey, team.teamKey())) {
			Map<?, ?> flow = (Map<?, ?>) call(HttpMethod.GET, "/api/sessions/" + pk, viewer, null).body().get("workFlow");
			assertThat((List<?>) flow.get("turns")).hasSize(1);
			assertThat(flow.toString()).doesNotContain("2026-12-10");
		}
		// 세션 주인은 작업 흐름 없이 자세한 타임라인을 본다.
		assertThat(call(HttpMethod.GET, "/api/sessions/" + pk, yejunKey, null).body().get("workFlow")).isNull();

		assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("activityUnit", "1h")).body()
			.get("activityUnit")).isEqualTo("1h");
		// 이 칸을 빼고 다른 값만 바꿔도 그대로다. 목록에 없는 값은 400.
		assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("summaryFrequency", "reduced")).body()
			.get("activityUnit")).isEqualTo("1h");
		assertThat(call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("activityUnit", "5h")).status())
			.isEqualTo(400);

		// 다른 팀원과 팀 키: 시작 15시, 마지막 활동 16시로 묶인다.
		for (String viewer : List.of(jiminKey, team.teamKey())) {
			Map<?, ?> item = session(viewer, team);
			assertThat(item.get("startedAt")).isEqualTo("2026-12-10T06:00:00Z");
			assertThat(item.get("lastEventAt")).isEqualTo("2026-12-10T07:00:00Z");
			assertThat(((Number) item.get("durationSeconds")).longValue()).isEqualTo(3600);

			Map<?, ?> detail = call(HttpMethod.GET, "/api/sessions/" + item.get("id"), viewer, null).body();
			assertThat((List<?>) detail.get("events")).isEmpty();
			assertThat(((Number) detail.get("timeUnitMinutes")).intValue()).isEqualTo(60);
		}

		// 검색 결과의 세션 시각도 묶인다(본인 검색은 그대로).
		Map<?, ?> found = (Map<?, ?>) ((List<?>) call(HttpMethod.GET, "/api/teams/" + team.id() + "/search?kind=session",
				jiminKey, null).body().get("items")).getFirst();
		assertThat(found.get("at")).isEqualTo("2026-12-10T07:00:00Z");
		Map<?, ?> ownFound = (Map<?, ?>) ((List<?>) call(HttpMethod.GET, "/api/teams/" + team.id() + "/search?kind=session",
				yejunKey, null).body().get("items")).getFirst();
		assertThat(ownFound.get("at")).isEqualTo("2026-12-10T07:05:00Z");

		// 본인은 분 단위 그대로, 이벤트 타임라인도 그대로다.
		Map<?, ?> own = session(yejunKey, team);
		assertThat(own.get("startedAt")).isEqualTo("2026-12-10T06:07:00Z");
		Map<?, ?> ownDetail = call(HttpMethod.GET, "/api/sessions/" + own.get("id"), yejunKey, null).body();
		assertThat((List<?>) ownDetail.get("events")).hasSize(4);
		assertThat(((Number) ownDetail.get("timeUnitMinutes")).intValue()).isZero();

		// 3시간: 한국 시간 0·3·6…시에 끊는다(15:07 → 15시, 16:05 → 15시).
		call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("activityUnit", "3h"));
		Map<?, ?> three = session(jiminKey, team);
		assertThat(three.get("startedAt")).isEqualTo("2026-12-10T06:00:00Z");
		assertThat(three.get("lastEventAt")).isEqualTo("2026-12-10T06:00:00Z");

		// 기록 연결 확인(팀 키): 받은 시각도 3시간 단위로 묶인다.
		List<?> status = call(HttpMethod.GET, "/api/teams/" + team.id() + "/record-status", team.teamKey(), null).list();
		Map<?, ?> yejunRow = status.stream()
			.map(Map.class::cast)
			.filter(r -> r.get("aiAt") != null)
			.findFirst()
			.orElseThrow();
		long ai = Instant.parse((String) yejunRow.get("aiAt")).getEpochSecond();
		assertThat((ai + 9 * 3600) % (3 * 3600)).isZero();

		// 분 단위로 되돌리면 다시 그대로 보인다.
		call(HttpMethod.PUT, "/api/me/models", yejunKey, Map.of("activityUnit", "minute"));
		assertThat(session(jiminKey, team).get("startedAt")).isEqualTo("2026-12-10T06:07:00Z");
	}

	private void event(String key, String sid, String type, String at, String tool) {
		Map<String, Object> e = new HashMap<>();
		e.put("eventId", "e-" + UUID.randomUUID());
		e.put("event", type);
		e.put("agent", "claude-code");
		e.put("sessionId", sid);
		e.put("occurredAt", at);
		if (tool != null) {
			e.put("toolName", tool);
		}
		assertThat(call(HttpMethod.POST, "/v1/events", key, e).status()).isBetween(200, 299);
	}

	private Map<?, ?> session(String key, TeamInfo.Created team) {
		List<?> list = call(HttpMethod.GET, "/api/teams/" + team.id() + "/sessions", key, null).list();
		assertThat(list).hasSize(1);
		return (Map<?, ?>) list.getFirst();
	}

	private String memberKey(TeamInfo.Created team, String name) {
		Map<?, ?> member = call(HttpMethod.POST, "/api/teams/" + team.id() + "/members", team.teamKey(),
				Map.of("name", name, "agent", "claude-code")).body();
		return (String) call(HttpMethod.POST, "/api/teams/" + team.id() + "/members/" + member.get("id") + "/keys",
				team.teamKey(), null).body().get("key");
	}

	// ---- 도움 ----

	record Res(int status, Map<?, ?> body, List<?> list) {
	}

	private Res call(HttpMethod method, String path, String key, Object body) {
		RestClient.RequestBodySpec spec = http.method(method)
			.uri(path)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON);
		if (body != null) {
			spec.body(body);
		}
		return spec.exchange((req, res) -> {
			String raw = new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
			Map<?, ?> map = null;
			List<?> list = null;
			if (res.getStatusCode().is2xxSuccessful() && !raw.isBlank()) {
				var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
				Object parsed = mapper.readValue(raw, Object.class);
				map = parsed instanceof Map<?, ?> m ? m : null;
				list = parsed instanceof List<?> l ? l : null;
			}
			return new Res(res.getStatusCode().value(), map, list);
		});
	}

	private TeamInfo.Created createTeam() {
		return http.post()
			.uri("/api/teams")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", "모델팀-" + UUID.randomUUID().toString().substring(0, 8)))
			.retrieve()
			.body(TeamInfo.Created.class);
	}

}
