package dev.teamai;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamInfo;

import static org.assertj.core.api.Assertions.assertThat;

/** 키트 버전 차이 경고(ops/01): 팀원별 마지막 키트 버전을 기억하고 서버가 아는 최신보다 낮으면 '키트 갱신 필요'. */
class KitVersionIntegrationTest extends OpsIntegrationSupport {

	@Test
	void serverLatestKitVersionMatchesTheKitVersionFile() throws Exception {
		String kit = Files.readString(Path.of("..", ".teamai", "VERSION"), StandardCharsets.UTF_8).strip();
		Properties props = new Properties();
		try (var in = getClass().getResourceAsStream("/application.properties")) {
			props.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
		}
		// ${TEAMAI_KIT_LATEST_VERSION:2026.12.11.1} 의 기본값이 키트 파일과 같아야 배포한 서버가 최신 키트를 안다.
		String latest = props.getProperty("teamai.kit.latest-version").replaceAll("^\\$\\{[^:]+:(.*)}$", "$1");
		assertThat(latest).isEqualTo(kit);
	}

	@Test
	void membersOnAnOlderKitAreMarkedAndTheLatestVersionIsOnMe() {
		TeamInfo.Created team = createTeam("키트팀");
		String current = memberKey(team, "최신");
		String older = memberKey(team, "옛판");
		String legacy = memberKey(team, "버전없음");
		addMember(team, "안보냄");

		send(current, "SessionStart", "s-current", Map.of("kitVersion", "2026.12.11.1"));
		send(older, "SessionStart", "s-older", Map.of("kitVersion", "2026.11.20"));
		send(legacy, "SessionStart", "s-legacy", Map.of());

		assertThat(member(team, "최신").kitOutdated()).isFalse();
		assertThat(member(team, "최신").kitVersion()).isEqualTo("2026.12.11.1");
		assertThat(member(team, "옛판").kitOutdated()).isTrue();
		assertThat(member(team, "옛판").kitVersion()).isEqualTo("2026.11.20");
		// 버전을 싣지 않는 옛 키트도 갱신이 필요하다.
		assertThat(member(team, "버전없음").kitOutdated()).isTrue();
		assertThat(member(team, "버전없음").kitVersion()).isNull();
		// 아직 아무것도 안 보낸 팀원은 모르므로 표시하지 않는다.
		assertThat(member(team, "안보냄").kitOutdated()).isFalse();

		Map<?, ?> me = ok(HttpMethod.GET, "/api/me", older, null, Map.class);
		assertThat(me.get("latestKitVersion")).isEqualTo("2026.12.11.1");
		assertThat(((Map<?, ?>) me.get("member")).get("kitOutdated")).isEqualTo(true);

		// 홈 화면 팀원 칸에도 같은 판정이 실린다.
		Map<?, ?> home = ok(HttpMethod.GET, "/api/teams/" + team.id() + "/home", team.teamKey(), null, Map.class);
		Map<String, Object> outdatedByName = new java.util.HashMap<>();
		for (Object p : (List<?>) home.get("people")) {
			outdatedByName.put((String) ((Map<?, ?>) p).get("name"), ((Map<?, ?>) p).get("kitOutdated"));
		}
		assertThat(outdatedByName).containsEntry("최신", false).containsEntry("옛판", true).containsEntry("안보냄", false);

		// 갱신하면 표시가 사라진다. 묶음으로 보내면 마지막(지금) 이벤트가 이긴다.
		send(older, "Stop", "s-older", Map.of("kitVersion", "2026.12.11.1"));
		assertThat(member(team, "옛판").kitOutdated()).isFalse();
	}

	@Test
	void intellijEventsWithoutAVersionDoNotChangeTheKitVerdict() {
		TeamInfo.Created team = createTeam("확장팀");
		String key = memberKey(team, "확장");
		send(key, "SessionStart", "s-1", Map.of("kitVersion", "2026.12.11.1"));
		send(key, "HumanWork", "ide-editing", Map.of("agent", "intellij", "changedFiles", List.of("a.txt")));
		MemberInfo m = member(team, "확장");
		assertThat(m.kitVersion()).isEqualTo("2026.12.11.1");
		assertThat(m.kitOutdated()).isFalse();

		send(key, "HumanWork", "ide-editing",
				Map.of("agent", "intellij", "changedFiles", List.of("a.txt"), "kitVersion", "2026.10.01"));
		assertThat(member(team, "확장").kitOutdated()).isTrue();
	}

}
