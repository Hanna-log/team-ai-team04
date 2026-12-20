package dev.teamai.search.internal;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;

import org.springframework.stereotype.Component;

import dev.teamai.search.SearchQuery;
import dev.teamai.search.SearchView;

/**
 * 기록 검색 SQL. 여러 모듈의 표를 읽기 전용으로 한 번에 훑는다(ADR 0017): 종류마다 최신순 {@code limit}개를 뽑아 {@code union all}로
 * 합친 뒤 다시 최신순으로 자른다. 모든 갈래는 {@code team_id = :team}으로 묶여 다른 팀 데이터는 나오지 않는다.
 * <p>
 * 부분 일치 식은 V27 트라이그램 인덱스의 식과 글자까지 같아야 인덱스를 쓴다.
 */
@Component
public class SearchSql {

	/** 줄 의견은 결과에서 {@link SearchView#REVIEW} 종류로 보인다. */
	public static final String REVIEW_LINE = "reviewLine";

	/** V27 {@code agent_session_search_trgm}과 같은 식. */
	static final String SESSION_TEXT = "(coalesce(s.summary_headline, '') || ' ' || coalesce(s.summary_done, '') || ' ' "
			+ "|| coalesce(s.summary_decisions, '') || ' ' || coalesce(s.summary_heads_up, '') || ' ' "
			+ "|| coalesce(s.summary_remaining, '') || ' ' || coalesce(s.summary, ''))";

	/** V27 {@code work_card_search_trgm}과 같은 식. */
	static final String CARD_TEXT = "(c.title || ' ' || coalesce(c.description, '') || ' ' || coalesce(c.github_issue_title, ''))";

	/** V27 {@code pr_review_comment_search_trgm}과 같은 식. */
	static final String REVIEW_LINE_TEXT = "(coalesce(rc.path, '') || ' ' || rc.body)";

	private static final String CARD_TITLE = "cast(coalesce(c.github_issue_title, c.title) as text)";

	private static final String NO_UUID = "cast(null as uuid)";

	private static final String NO_TEXT = "cast(null as text)";

	private static final String[] COLUMNS = { "kind", "id", "at", "member_id", "session_pk", "card_id", "card_number",
			"card_title", "f1", "f2", "f3", "f4", "f5", "f6", "x1", "x2", "x3" };

	private final EntityManager em;

	SearchSql(EntityManager em) {
		this.em = em;
	}

	/**
	 * 검색 결과 한 줄의 원자료. {@code f1}~{@code f6}·{@code x1}~{@code x3}의 뜻은 종류마다 다르다(각 갈래의 주석 참고).
	 */
	public record Row(String kind, UUID id, Instant at, UUID memberId, UUID sessionPk, UUID cardId, Integer cardNumber,
			String cardTitle, String f1, String f2, String f3, String f4, String f5, String f6, String x1, String x2,
			String x3) {
	}

	/** 조건에 맞는 기록을 최신순으로 {@code fetch}개까지. 쿼리 한 번. */
	@SuppressWarnings("unchecked")
	public List<Row> find(UUID teamId, SearchQuery q, int fetch) {
		List<String> branches = new ArrayList<>();
		if (q.includes(SearchView.SESSION)) {
			branches.add(sessions(q, false));
		}
		if (q.includes(SearchView.COMMIT)) {
			branches.add(sessions(q, true));
		}
		if (q.includes(SearchView.PROMPT)) {
			branches.add(prompts(q));
		}
		if (q.includes(SearchView.CARD)) {
			branches.add(cards(q));
		}
		// 경로가 없는 기록(댓글·리뷰 본문·인수인계)은 파일로 거르면 빠지고, 팀원과 이어지지 않은 리뷰는 사람으로 거르면 빠진다.
		if (q.includes(SearchView.COMMENT) && q.file() == null) {
			branches.add(comments(q));
		}
		if (q.includes(SearchView.REVIEW) && q.member() == null) {
			if (q.file() == null) {
				branches.add(reviews(q));
			}
			branches.add(reviewLines(q));
		}
		if (q.includes(SearchView.HANDOFF) && q.file() == null) {
			branches.add(handoffs(q));
		}
		if (branches.isEmpty()) {
			return List.of();
		}
		String sql = "select * from (" + String.join(" union all ", branches)
				+ ") u order by u.at desc, u.id desc limit :lim";
		Query query = em.createNativeQuery(sql);
		params(teamId, q, fetch).forEach(query::setParameter);
		List<Object[]> rows = query.getResultList();
		List<Row> result = new ArrayList<>(rows.size());
		for (Object[] r : rows) {
			result.add(new Row((String) r[0], (UUID) r[1], instant(r[2]), (UUID) r[3], (UUID) r[4], (UUID) r[5],
					r[6] == null ? null : ((Number) r[6]).intValue(), (String) r[7], (String) r[8], (String) r[9],
					(String) r[10], (String) r[11], (String) r[12], (String) r[13], (String) r[14], (String) r[15],
					(String) r[16]));
		}
		return result;
	}

	/** 세션들이 바꾼 파일(경로 순). 쿼리 한 번. */
	@SuppressWarnings("unchecked")
	public Map<UUID, List<String>> files(Collection<UUID> sessionPks) {
		if (sessionPks.isEmpty()) {
			return Map.of();
		}
		List<Object[]> rows = em
			.createNativeQuery("select f.session_pk, f.path from session_file f where f.session_pk in (:pks) order by f.path")
			.setParameter("pks", List.copyOf(sessionPks))
			.getResultList();
		Map<UUID, List<String>> result = new HashMap<>();
		for (Object[] r : rows) {
			result.computeIfAbsent((UUID) r[0], k -> new ArrayList<>()).add((String) r[1]);
		}
		return result;
	}

	private static Map<String, Object> params(UUID teamId, SearchQuery q, int fetch) {
		Map<String, Object> params = new LinkedHashMap<>();
		params.put("team", teamId);
		params.put("lim", fetch);
		List<String> patterns = q.likePatterns();
		for (int i = 0; i < patterns.size(); i++) {
			params.put("t" + i, patterns.get(i));
		}
		if (q.file() != null) {
			params.put("file", q.fileIsGlob() ? q.fileRegex() : q.fileLike());
			if (q.includes(SearchView.CARD)) {
				params.put("scope", q.scopeLike());
			}
		}
		if (q.member() != null) {
			params.put("member", q.member());
		}
		if (q.from() != null) {
			params.put("fromAt", q.from());
		}
		if (q.to() != null) {
			params.put("toAt", q.to());
		}
		if (q.cursor() != null) {
			params.put("cursorAt", q.cursor().at());
			params.put("cursorId", q.cursor().id());
		}
		return params;
	}

	/** 갈래의 select 목록. 갈래마다 이름을 붙여 어느 갈래가 먼저 와도 바깥 정렬이 같은 이름을 쓴다. */
	private static StringBuilder select(String... exprs) {
		StringBuilder sql = new StringBuilder("(select ");
		for (int i = 0; i < COLUMNS.length; i++) {
			if (i > 0) {
				sql.append(", ");
			}
			sql.append(exprs[i]).append(" as ").append(COLUMNS[i]);
		}
		return sql;
	}

	/** AI 세션({@code commit = false}) 또는 직접 작업 커밋. f1~f6 요약 칸(커밋은 f6 메시지), x1 에이전트·커밋 해시, x2 브랜치. */
	private static String sessions(SearchQuery q, boolean commit) {
		StringBuilder sql = select("'" + (commit ? SearchView.COMMIT : SearchView.SESSION) + "'", "s.id",
				"s.last_event_at", "s.member_id", "s.id", "s.card_id", "c.number", CARD_TITLE,
				"cast(s.summary_headline as text)", "s.summary_done", "s.summary_decisions", "s.summary_heads_up",
				"s.summary_remaining", "s.summary", commit ? "cast(s.commit_hash as text)" : "cast(s.agent as text)",
				"cast(s.commit_branch as text)", NO_TEXT)
			.append(" from agent_session s left join work_card c on c.id = s.card_id where s.team_id = :team and s.commit_hash is ")
			.append(commit ? "not null" : "null");
		for (int i = 0; i < q.terms().size(); i++) {
			sql.append(" and (")
				.append(SESSION_TEXT)
				.append(" ilike :t")
				.append(i)
				.append(" or exists (select 1 from session_file f where f.session_pk = s.id and f.path ilike :t")
				.append(i)
				.append("))");
		}
		if (q.file() != null) {
			sql.append(" and exists (select 1 from session_file f where f.session_pk = s.id and ")
				.append(fileMatch(q, "f.path"))
				.append(")");
		}
		if (q.member() != null) {
			sql.append(" and s.member_id = :member");
		}
		return tail(sql, q, "s.last_event_at", "s.id");
	}

	/** 팀에 공유된 원문. 원문 공유를 켜고 보낸 이벤트만 {@code prompt}가 채워져 있다. f1 원문, f2 그 세션 한 줄 요약, x1 에이전트. */
	private static String prompts(SearchQuery q) {
		StringBuilder sql = select("'" + SearchView.PROMPT + "'", "e.id", "e.occurred_at", "e.member_id", "s.id",
				"s.card_id", "c.number", CARD_TITLE, "e.prompt", "cast(s.summary_headline as text)", NO_TEXT, NO_TEXT,
				NO_TEXT, NO_TEXT, "cast(s.agent as text)", NO_TEXT, NO_TEXT)
			.append(" from agent_event e join agent_session s on s.member_id = e.member_id and s.session_id = e.session_id"
					+ " left join work_card c on c.id = s.card_id"
					+ " where e.team_id = :team and s.team_id = :team and e.prompt is not null");
		for (int i = 0; i < q.terms().size(); i++) {
			sql.append(" and e.prompt ilike :t").append(i);
		}
		if (q.file() != null) {
			sql.append(" and exists (select 1 from session_file f where f.session_pk = s.id and ")
				.append(fileMatch(q, "f.path"))
				.append(")");
		}
		if (q.member() != null) {
			sql.append(" and e.member_id = :member");
		}
		return tail(sql, q, "e.occurred_at", "e.id");
	}

	/** 카드. 사람은 담당자. f1 제목, f2 설명, f3 GitHub 이슈 제목, x1 상태. */
	private static String cards(SearchQuery q) {
		StringBuilder sql = select("'" + SearchView.CARD + "'", "c.id", "c.updated_at", "c.assignee_id", NO_UUID,
				"c.id", "c.number", CARD_TITLE, "cast(c.title as text)", "c.description", "c.github_issue_title",
				NO_TEXT, NO_TEXT, NO_TEXT, "cast(c.status as text)", NO_TEXT, NO_TEXT)
			.append(" from work_card c where c.team_id = :team"
					+ " and not (c.hidden and c.status = 'TODO' and coalesce(c.github_issue_state, '') = 'open')");
		for (int i = 0; i < q.terms().size(); i++) {
			sql.append(" and ").append(CARD_TEXT).append(" ilike :t").append(i);
		}
		if (q.file() != null) {
			sql.append(" and (exists (select 1 from agent_session s join session_file f on f.session_pk = s.id"
					+ " where s.card_id = c.id and s.team_id = :team and ")
				.append(fileMatch(q, "f.path"))
				.append(") or c.file_scope ilike :scope)");
		}
		if (q.member() != null) {
			sql.append(" and c.assignee_id = :member");
		}
		return tail(sql, q, "c.updated_at", "c.id");
	}

	/** 카드 대화 댓글. f1 본문. */
	private static String comments(SearchQuery q) {
		StringBuilder sql = select("'" + SearchView.COMMENT + "'", "m.id", "m.created_at", "m.member_id", NO_UUID,
				"c.id", "c.number", CARD_TITLE, "cast(m.body as text)", NO_TEXT, NO_TEXT, NO_TEXT, NO_TEXT, NO_TEXT,
				NO_TEXT, NO_TEXT, NO_TEXT)
			.append(" from card_comment m join work_card c on c.id = m.card_id where m.team_id = :team");
		for (int i = 0; i < q.terms().size(); i++) {
			sql.append(" and m.body ilike :t").append(i);
		}
		if (q.member() != null) {
			sql.append(" and m.member_id = :member");
		}
		return tail(sql, q, "m.created_at", "m.id");
	}

	/** PR 리뷰 본문. f1 본문, f3 상태, x1 GitHub 아이디, x2 PR 번호, x3 PR 주소. */
	private static String reviews(SearchQuery q) {
		StringBuilder sql = select("'" + SearchView.REVIEW + "'", "r.id", "r.submitted_at", NO_UUID, NO_UUID, "c.id",
				"c.number", CARD_TITLE, "r.body", NO_TEXT, "cast(r.state as text)", NO_TEXT, NO_TEXT, NO_TEXT,
				"cast(r.author_login as text)", "cast(r.pr_number as text)", "cast(r.pr_url as text)")
			.append(" from pr_review r join work_card c on c.id = r.card_id where r.team_id = :team"
					+ " and r.body is not null and r.body <> ''");
		for (int i = 0; i < q.terms().size(); i++) {
			sql.append(" and r.body ilike :t").append(i);
		}
		return tail(sql, q, "r.submitted_at", "r.id");
	}

	/** PR 줄 의견. f1 본문, f2 경로, f3 상태, f4 줄 번호, x1 GitHub 아이디, x2 PR 번호, x3 PR 주소. */
	private static String reviewLines(SearchQuery q) {
		StringBuilder sql = select("'" + REVIEW_LINE + "'", "rc.id", "rc.created_at", NO_UUID, NO_UUID, "c.id",
				"c.number", CARD_TITLE, "rc.body", "cast(rc.path as text)", "cast(r.state as text)",
				"cast(rc.line as text)", NO_TEXT, NO_TEXT, "cast(rc.author_login as text)", "cast(r.pr_number as text)",
				"cast(r.pr_url as text)")
			.append(" from pr_review_comment rc join pr_review r on r.id = rc.review_id join work_card c on c.id = rc.card_id"
					+ " where rc.team_id = :team");
		for (int i = 0; i < q.terms().size(); i++) {
			sql.append(" and ").append(REVIEW_LINE_TEXT).append(" ilike :t").append(i);
		}
		if (q.file() != null) {
			sql.append(" and rc.path is not null and ").append(fileMatch(q, "rc.path"));
		}
		return tail(sql, q, "rc.created_at", "rc.id");
	}

	/** 인수인계: 담당자가 사람에서 사람으로 바뀐 카드 활동. 사람은 넘겨받은 팀원, f1 카드 제목, x1 넘겨준 팀원 아이디. */
	private static String handoffs(SearchQuery q) {
		StringBuilder sql = select("'" + SearchView.HANDOFF + "'", "a.id", "a.occurred_at", "a.to_member_id", NO_UUID,
				"c.id", "c.number", CARD_TITLE, CARD_TITLE, NO_TEXT, NO_TEXT, NO_TEXT, NO_TEXT, NO_TEXT,
				"cast(a.from_member_id as text)", NO_TEXT, NO_TEXT)
			.append(" from card_activity a join work_card c on c.id = a.card_id where a.team_id = :team"
					+ " and a.kind = 'ASSIGNEE_CHANGED' and a.from_member_id is not null and a.to_member_id is not null");
		for (int i = 0; i < q.terms().size(); i++) {
			sql.append(" and coalesce(c.github_issue_title, c.title) ilike :t").append(i);
		}
		if (q.member() != null) {
			sql.append(" and (a.to_member_id = :member or a.from_member_id = :member)");
		}
		return tail(sql, q, "a.occurred_at", "a.id");
	}

	private static String fileMatch(SearchQuery q, String column) {
		return column + (q.fileIsGlob() ? " ~* :file" : " ilike :file");
	}

	/** 기간·커서·최신순·갈래별 상한. */
	private static String tail(StringBuilder sql, SearchQuery q, String at, String id) {
		if (q.from() != null) {
			sql.append(" and ").append(at).append(" >= :fromAt");
		}
		if (q.to() != null) {
			sql.append(" and ").append(at).append(" < :toAt");
		}
		if (q.cursor() != null) {
			sql.append(" and (").append(at).append(", ").append(id).append(") < (:cursorAt, :cursorId)");
		}
		return sql.append(" order by ").append(at).append(" desc, ").append(id).append(" desc limit :lim)").toString();
	}

	private static Instant instant(Object value) {
		return switch (value) {
			case Instant i -> i;
			case OffsetDateTime o -> o.toInstant();
			case ZonedDateTime z -> z.toInstant();
			case Timestamp t -> t.toInstant();
			default -> throw new IllegalStateException("시각 형식을 알 수 없습니다: " + value.getClass());
		};
	}

}
