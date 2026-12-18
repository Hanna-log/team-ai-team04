package dev.teamai.teamdata;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Array;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import dev.teamai.common.ApiException;
import dev.teamai.ingest.EventService;
import dev.teamai.team.AuditLog;
import dev.teamai.team.Caller;
import dev.teamai.team.TeamInfo;
import dev.teamai.team.TeamService;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 팀 데이터 내보내기(zip 안 JSON 파일), 삭제 예정 30일 지난 팀의 실제 삭제, 원문 보존 기간 정리(ops/01).
 * <ul>
 * <li>내보내기에는 키 해시·키 앞부분·세션 토큰이 없다(이름에 {@code hash}·{@code token}·{@code key_prefix}가 든 칸은 빼고, 팀원은 고른
 * 칸만). 원문은 팀원이 공유를 켜고 보낸 것만 서버에 있으므로 그것만 담긴다.</li>
 * <li>실제 삭제는 DB 카탈로그에서 외래 키를 읽어 팀 범위 표를 자식부터 지운다. 다른 모듈이 표를 더해도({@code team_id} 칸이나 팀 범위 표를
 * 가리키는 외래 키가 있으면) 함께 지워진다.</li>
 * <li>기록 초기화는 같은 방법에서 {@link #KEPT_ON_RESET}만 빼고 지운다.</li>
 * </ul>
 */
@Service
public class TeamDataService {

	private static final Logger log = LoggerFactory.getLogger(TeamDataService.class);

	private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

	/** 내보낼 표: zip 안 파일 이름 → 팀 범위 SELECT. {@code :team}에 팀 아이디가 들어간다. */
	private static final Map<String, String> EXPORTS = exports();

	/**
	 * 기록을 초기화해도 남기는 표: 팀·팀원·키·로그인, 알림·요약·관측 설정. 매일 요약 발송 표시도 남긴다(지우면 오늘 요약이 한 번 더
	 * 간다). 새 설정 표를 더하면 여기에도 넣는다.
	 */
	static final Set<String> KEPT_ON_RESET = Set.of("team", "member", "member_key", "web_session", "digest_setting",
			"digest_delivery", "alert_setting", "team_observability");

	private final JdbcClient sql;

	private final TeamService teams;

	private final AuditLog audit;

	private final EventService events;

	private final TransactionTemplate tx;

	private final Clock clock;

	TeamDataService(JdbcClient sql, TeamService teams, AuditLog audit, EventService events, TransactionTemplate tx,
			Optional<Clock> clock) {
		this.sql = sql;
		this.teams = teams;
		this.audit = audit;
		this.events = events;
		this.tx = tx;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	private static Map<String, String> exports() {
		Map<String, String> m = new LinkedHashMap<>();
		m.put("members.json", """
				select id, name, agent, created_at, removed_at, kit_version, kit_seen_at, share_prompts
				from member where team_id = :team order by created_at, id""");
		m.put("sessions.json", "select * from agent_session where team_id = :team order by started_at, id");
		m.put("session-files.json", """
				select f.* from session_file f join agent_session s on s.id = f.session_pk
				where s.team_id = :team order by s.started_at, f.id""");
		m.put("session-tests.json", """
				select t.* from session_test_run t join agent_session s on s.id = t.session_pk
				where s.team_id = :team order by s.started_at, t.id""");
		m.put("prompts.json", """
				select id, member_id, session_id, occurred_at, prompt from agent_event
				where team_id = :team and prompt is not null order by occurred_at, id""");
		m.put("human-work.json", "select * from human_work where team_id = :team order by 1");
		m.put("cards.json", "select * from work_card where team_id = :team order by number");
		m.put("card-comments.json", "select * from card_comment where team_id = :team order by created_at, id");
		m.put("card-activity.json", "select * from card_activity where team_id = :team order by 1");
		m.put("reviews.json", "select * from pr_review where team_id = :team order by 1");
		m.put("review-comments.json", "select * from pr_review_comment where team_id = :team order by 1");
		m.put("summary-edits.json", "select * from session_summary_edit where team_id = :team order by edited_at, id");
		m.put("rules.json", "select * from rule_version where team_id = :team order by path, version_no");
		return m;
	}

	/** 팀 데이터 전체를 zip(JSON 파일 묶음)으로 만든다(팀 키 전용). 감사 기록에 남긴다. */
	public byte[] export(Caller caller, UUID teamId) {
		caller.requireTeamKey(teamId);
		TeamInfo team = teams.team(teamId);
		Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
			Map<String, Object> about = new LinkedHashMap<>();
			about.put("team", Map.of("id", team.id().toString(), "name", team.name(), "createdAt",
					team.createdAt().toString()));
			about.put("exportedAt", now.toString());
			TeamInfo.DataPolicy policy = teams.dataPolicy(caller, teamId);
			about.put("promptRetentionDays", policy.promptRetentionDays());
			about.put("files", EXPORTS.keySet());
			about.put("excluded", List.of("키 해시와 키 앞부분, 웹 세션", "공유하지 않은 원문(서버에 없어요)", "감사 기록"));
			put(zip, "team.json", JSON.writeValueAsBytes(about));
			for (Map.Entry<String, String> e : EXPORTS.entrySet()) {
				put(zip, e.getKey(), JSON.writeValueAsBytes(rows(e.getValue(), teamId)));
			}
			put(zip, "README.txt", readme(team, now).getBytes(StandardCharsets.UTF_8));
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		audit.record(caller, AuditLog.Action.TEAM_EXPORTED, team.name(), "팀 데이터 zip 내려받음");
		return bytes.toByteArray();
	}

	private static String readme(TeamInfo team, Instant now) {
		return """
				team-ai 팀 데이터 내보내기
				팀: %s
				만든 때: %s (UTC)

				team.json            팀 정보와 보관 정책
				members.json         팀원(나간 팀원 포함)
				sessions.json        세션과 세션 요약
				session-files.json   세션이 바꾼 파일
				session-tests.json   세션 테스트 실행
				prompts.json         팀원이 공유를 켜고 보낸 원문만
				human-work.json      직접 작업
				cards.json           작업 카드
				card-comments.json   카드 대화
				card-activity.json   카드 활동
				reviews.json         PR 리뷰
				review-comments.json PR 리뷰 댓글
				rules.json           공용 규칙 이력

				들어 있지 않은 것: 키 해시와 키 앞부분, 웹 세션, 공유하지 않은 원문(서버에 없어요), 감사 기록.
				""".formatted(team.name(), now);
	}

	private static void put(ZipOutputStream zip, String name, byte[] content) throws IOException {
		zip.putNextEntry(new ZipEntry(name));
		zip.write(content);
		zip.closeEntry();
	}

	private List<Map<String, Object>> rows(String query, UUID teamId) {
		return sql.sql(query).param("team", teamId).query((rs, i) -> {
			var meta = rs.getMetaData();
			Map<String, Object> row = new LinkedHashMap<>();
			for (int c = 1; c <= meta.getColumnCount(); c++) {
				String name = meta.getColumnLabel(c).toLowerCase(Locale.ROOT);
				if (secret(name)) {
					continue;
				}
				row.put(name, plain(rs.getObject(c)));
			}
			return row;
		}).list();
	}

	/** 키·세션 비밀에 닿는 칸은 내보내지 않는다. */
	static boolean secret(String column) {
		return column.contains("hash") || column.contains("token") || column.endsWith("key_prefix");
	}

	private static Object plain(Object v) throws SQLException {
		return switch (v) {
			case null -> null;
			case java.sql.Timestamp t -> t.toInstant().toString();
			case OffsetDateTime t -> t.toInstant().toString();
			case java.time.temporal.Temporal t -> t.toString();
			case java.util.Date d -> d.toString();
			case UUID u -> u.toString();
			case Array a -> {
				Object arr = a.getArray();
				List<Object> list = new ArrayList<>();
				if (arr instanceof Object[] objects) {
					for (Object o : objects) {
						list.add(plain(o));
					}
				}
				yield list;
			}
			case Number n -> n;
			case Boolean b -> b;
			case String s -> s;
			case byte[] ignored -> null;
			default -> v.toString();
		};
	}

	/** 삭제 예정 30일 지난 팀을 실제로 지우고, 원문 보존 기간이 지난 원문을 지운다(한 시간마다). */
	@Scheduled(fixedDelayString = "${teamai.data.cleanup-delay-ms:3600000}", initialDelayString = "${teamai.data.cleanup-initial-delay-ms:60000}")
	public void cleanup() {
		deleteDueTeams();
		clearExpiredPrompts();
	}

	/** 삭제 예정 30일 지난 팀을 실제로 지운다. 지운 팀 수. */
	public int deleteDueTeams() {
		int n = 0;
		for (UUID teamId : teams.teamsDueForDeletion()) {
			tx.executeWithoutResult(s -> purge(teamId));
			log.info("팀 데이터를 실제로 지웠어요: team={}", teamId);
			n++;
		}
		return n;
	}

	/** 원문 보존 기간이 지난 원문을 지운다(이벤트 행은 남긴다). 지운 원문 수. */
	public int clearExpiredPrompts() {
		Instant now = clock.instant();
		int n = 0;
		for (Map.Entry<UUID, Integer> e : teams.promptRetentions().entrySet()) {
			n += events.clearPromptsBefore(e.getKey(), now.minus(e.getValue(), ChronoUnit.DAYS));
		}
		return n;
	}

	/**
	 * 팀원·키·설정은 남기고 카드·세션·요약·규칙 이력·감사 기록 같은 기록만 모두 지운다(팀 키 전용, 팀 이름 확인). 되돌릴 수 없다. 감사 기록에는 초기화했다는 한 줄만 새로 남는다. 카드 번호는 다시 1번부터
	 * 시작한다.
	 * @throws ApiException 400 팀 이름이 다를 때
	 */
	public void resetRecords(Caller caller, UUID teamId, String confirmName) {
		caller.requireTeamKey(teamId);
		String name = teams.team(teamId).name();
		if (confirmName == null || !name.equals(confirmName.strip())) {
			throw ApiException.badRequest("팀 이름이 맞지 않아요. 팀 이름을 그대로 입력해 주세요.");
		}
		tx.executeWithoutResult(s -> {
			delete(teamId, KEPT_ON_RESET);
			audit.record(caller, AuditLog.Action.TEAM_RECORDS_RESET, name, "팀원·키·설정은 남기고 기록을 모두 지움");
		});
		log.info("팀 기록을 초기화했어요: team={}", teamId);
	}

	/** 팀 범위의 모든 행을 지운다. 마지막에 팀 행을 지운다. */
	private void purge(UUID teamId) {
		delete(teamId, Set.of());
	}

	/** {@code kept}를 뺀 팀 범위의 모든 행을 외래 키 순서(자식 먼저)로 지운다. */
	private void delete(UUID teamId, Set<String> kept) {
		Set<String> tables = new HashSet<>(sql.sql("""
				select table_name from information_schema.tables
				where table_schema = current_schema() and table_type = 'BASE TABLE'""").query(String.class).list());
		Set<String> withTeamId = new HashSet<>(sql.sql("""
				select table_name from information_schema.columns
				where table_schema = current_schema() and column_name = 'team_id'""").query(String.class).list());
		List<Fk> fks = sql.sql("""
				select c.conrelid::regclass::text as child, a.attname as child_col,
				       c.confrelid::regclass::text as parent, pa.attname as parent_col
				from pg_constraint c
				join pg_attribute a on a.attrelid = c.conrelid and a.attnum = c.conkey[1]
				join pg_attribute pa on pa.attrelid = c.confrelid and pa.attnum = c.confkey[1]
				where c.contype = 'f' and c.connamespace = current_schema()::regnamespace
				and array_length(c.conkey, 1) = 1""")
			.query((rs, i) -> new Fk(unquote(rs.getString("child")), rs.getString("child_col"),
					unquote(rs.getString("parent")), rs.getString("parent_col")))
			.list();
		Map<String, String> scope = new HashMap<>();
		scope.put("team", "id = :team");
		withTeamId.stream().filter(tables::contains).forEach(t -> scope.put(t, "team_id = :team"));
		boolean grew = true;
		while (grew) {
			grew = false;
			for (Fk fk : fks) {
				if (!scope.containsKey(fk.child()) && scope.containsKey(fk.parent()) && !fk.child().equals(fk.parent())) {
					scope.put(fk.child(), fk.childCol() + " in (select " + fk.parentCol() + " from " + fk.parent()
							+ " where " + scope.get(fk.parent()) + ")");
					grew = true;
				}
			}
		}
		for (String table : deleteOrder(scope.keySet(), fks)) {
			if (kept.contains(table)) {
				continue;
			}
			int deleted = sql.sql("delete from " + table + " where " + scope.get(table)).param("team", teamId).update();
			log.debug("팀 삭제: {} {}행", table, deleted);
		}
	}

	/** 자식 표가 먼저 오게 정렬한다(자기 자신을 가리키는 외래 키는 무시). */
	static List<String> deleteOrder(Set<String> scoped, List<Fk> fks) {
		Map<String, Set<String>> referencedBy = new HashMap<>();
		for (String t : scoped) {
			referencedBy.put(t, new HashSet<>());
		}
		for (Fk fk : fks) {
			if (scoped.contains(fk.child()) && scoped.contains(fk.parent()) && !fk.child().equals(fk.parent())) {
				referencedBy.get(fk.parent()).add(fk.child());
			}
		}
		List<String> order = new ArrayList<>();
		Deque<String> ready = new ArrayDeque<>();
		referencedBy.entrySet().stream().filter(e -> e.getValue().isEmpty()).map(Map.Entry::getKey).sorted()
			.forEach(ready::add);
		Set<String> done = new HashSet<>();
		while (!ready.isEmpty()) {
			String t = ready.poll();
			if (!done.add(t)) {
				continue;
			}
			order.add(t);
			for (Map.Entry<String, Set<String>> e : referencedBy.entrySet()) {
				if (e.getValue().remove(t) && e.getValue().isEmpty() && !done.contains(e.getKey())) {
					ready.add(e.getKey());
				}
			}
		}
		if (order.size() != scoped.size()) {
			List<String> rest = new ArrayList<>(scoped);
			rest.removeAll(order);
			throw new IllegalStateException("외래 키가 돌고 돌아 지울 순서를 정하지 못했어요: " + rest);
		}
		return order;
	}

	private static String unquote(String name) {
		String n = name.startsWith("\"") && name.endsWith("\"") ? name.substring(1, name.length() - 1) : name;
		int dot = n.lastIndexOf('.');
		return dot >= 0 ? n.substring(dot + 1) : n;
	}

	record Fk(String child, String childCol, String parent, String parentCol) {
	}

	static List<String> exportFiles() {
		return Arrays.asList(EXPORTS.keySet().toArray(String[]::new));
	}

}
