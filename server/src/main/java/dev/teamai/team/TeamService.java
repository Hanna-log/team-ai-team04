package dev.teamai.team;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.common.ApiException;
import dev.teamai.team.internal.Keys;
import dev.teamai.team.internal.Member;
import dev.teamai.team.internal.MemberKey;
import dev.teamai.team.internal.MemberKeyRepository;
import dev.teamai.team.internal.MemberRepository;
import dev.teamai.team.internal.Team;
import dev.teamai.team.internal.TeamRepository;
import dev.teamai.team.internal.WebSession;
import dev.teamai.team.internal.WebSessionRepository;

/** team 모듈의 공개 API. 다른 모듈은 이 클래스와 같은 패키지의 레코드만 쓴다. */
@Service
@Transactional(readOnly = true)
public class TeamService {

	private static final Logger log = LoggerFactory.getLogger(TeamService.class);

	/** AI를 쓰지 않고 직접(IDE·Git)만 작업하는 팀원의 에이전트 값. */
	public static final String NO_AI = "none";

	public static final Set<String> AGENTS = Set.of("claude-code", "codex", "antigravity", NO_AI);

	private final TeamRepository teams;

	private final MemberRepository members;

	private final MemberKeyRepository keys;

	/** 웹 세션은 만든 뒤 14일이면 끝난다. */
	public static final Duration SESSION_MAX_AGE = Duration.ofDays(14);

	/** 웹 세션은 7일 동안 안 쓰면 끝난다. */
	public static final Duration SESSION_IDLE = Duration.ofDays(7);

	private final WebSessionRepository webSessions;

	private final Clock clock;

	private final ApplicationEventPublisher events;

	private final AuditLog audit;

	/** 서버가 아는 최신 키트 버전(`.teamai/VERSION`과 같아야 한다, ops/01). */
	private final String latestKitVersion;

	/** 삭제 예정으로 둔 뒤 실제로 지우기까지. */
	public static final Duration DELETION_GRACE = Duration.ofDays(30);

	/** 고를 수 있는 원문 보존 기간(일). {@code null}은 무기한. */
	public static final Set<Integer> PROMPT_RETENTION_CHOICES = Set.of(30, 90, 180);

	TeamService(TeamRepository teams, MemberRepository members, MemberKeyRepository keys,
			WebSessionRepository webSessions, ApplicationEventPublisher events, Optional<Clock> clock, AuditLog audit,
			@Value("${teamai.kit.latest-version:}") String latestKitVersion) {
		this.events = events;
		this.teams = teams;
		this.members = members;
		this.keys = keys;
		this.webSessions = webSessions;
		this.clock = clock.orElse(Clock.systemUTC());
		this.audit = audit;
		this.latestKitVersion = KitVersions.clean(latestKitVersion);
	}

	/** 서버가 아는 최신 키트 버전(없으면 {@code null}이고 경고하지 않는다). */
	public String latestKitVersion() {
		return latestKitVersion;
	}

	@Transactional
	public TeamInfo.Created createTeam(String name) {
		String teamKey = Keys.newTeamKey();
		Team team = teams.save(new Team(name.strip(), Keys.hash(teamKey), clock.instant()));
		log.info("team created teamId={}", team.getId());
		return new TeamInfo.Created(team.getId(), team.getName(), team.getCreatedAt(), teamKey);
	}

	@Transactional
	public MemberInfo addMember(Caller caller, UUID teamId, String name, String agent) {
		caller.requireTeamKey(teamId);
		requireTeamExists(teamId);
		if (!AGENTS.contains(agent)) {
			throw ApiException.badRequest("agent는 " + AGENTS + " 중 하나여야 합니다.");
		}
		if (members.existsByTeamIdAndNameAndRemovedAtIsNull(teamId, name.strip())) {
			throw ApiException.badRequest("같은 이름의 팀원이 이미 있습니다.");
		}
		Member member = members.save(new Member(teamId, name.strip(), agent, clock.instant()));
		audit.record(caller, AuditLog.Action.MEMBER_ADDED, member.getName(), agent);
		log.info("member added teamId={} memberId={} agent={}", teamId, member.getId(), agent);
		return toInfo(member, null);
	}

	/**
	 * 지금 팀원의 에이전트를 바꾼다(팀 키 전용). {@code none}이면 AI 안 씀(직접 작업만). 지난 세션 기록은 그대로 둔다. 같은 값이면 감사 기록 없이
	 * 끝난다.
	 */
	@Transactional
	public MemberInfo changeAgent(Caller caller, UUID teamId, UUID memberId, String agent) {
		caller.requireTeamKey(teamId);
		if (agent == null || !AGENTS.contains(agent)) {
			throw ApiException.badRequest("agent는 " + AGENTS + " 중 하나여야 합니다.");
		}
		Member member = members.findById(memberId)
			.filter(m -> m.getTeamId().equals(teamId))
			.orElseThrow(() -> ApiException.notFound("팀원을 찾을 수 없습니다."));
		if (member.getRemovedAt() != null) {
			throw ApiException.badRequest("나간 팀원의 에이전트는 바꿀 수 없습니다.");
		}
		String before = member.getAgent();
		if (!before.equals(agent)) {
			member.changeAgent(agent);
			members.save(member);
			audit.record(caller, AuditLog.Action.MEMBER_AGENT_CHANGED, member.getName(), before + " → " + agent);
		}
		return members(teamId).stream()
			.filter(m -> m.id().equals(memberId))
			.findFirst()
			.orElseThrow(() -> ApiException.notFound("팀원을 찾을 수 없습니다."));
	}

	/** 새 키를 발급하고 기존 키는 폐기한다. 원문은 이 응답에서 한 번만 보인다. */
	@Transactional
	public TeamInfo.IssuedKey issueKey(Caller caller, UUID teamId, UUID memberId) {
		caller.requireTeamKey(teamId);
		Member member = members.findById(memberId)
			.filter(m -> m.getTeamId().equals(teamId))
			.orElseThrow(() -> ApiException.notFound("팀원을 찾을 수 없습니다."));
		if (member.getRemovedAt() != null) {
			throw ApiException.badRequest("나간 팀원에게는 키를 발급할 수 없습니다. 같은 이름으로 다시 추가하세요.");
		}
		Instant now = clock.instant();
		List<MemberKey> old = keys.findByMemberIdAndRevokedAtIsNull(memberId);
		old.forEach(k -> k.revoke(now));
		keys.flush();
		webSessions.deleteByMemberId(memberId);
		String raw = Keys.newMemberKey();
		keys.save(new MemberKey(memberId, Keys.hash(raw), Keys.prefix(raw), now));
		audit.record(caller, old.isEmpty() ? AuditLog.Action.KEY_ISSUED : AuditLog.Action.KEY_REISSUED,
				member.getName(), old.isEmpty() ? "개인 키 발급" : "개인 키 재발급(옛 키 폐기)");
		return new TeamInfo.IssuedKey(member.getId(), member.getName(), raw, now);
	}

	/** 발급 화면에서 키 파일을 받았다(파일은 브라우저 안에서 만들므로 화면이 알려 준다). 팀 키 전용. */
	@Transactional
	public void keyFileDownloaded(Caller caller, UUID teamId, UUID memberId) {
		caller.requireTeamKey(teamId);
		Member member = members.findById(memberId)
			.filter(m -> m.getTeamId().equals(teamId))
			.orElseThrow(() -> ApiException.notFound("팀원을 찾을 수 없습니다."));
		audit.record(caller, AuditLog.Action.KEY_FILE_DOWNLOADED, member.getName(), "발급 화면에서 받음");
	}

	/**
	 * 팀원 내보내기(팀 키 전용, team/01). 개인 키를 모두 폐기하고 웹 세션을 끝내 바로 401이 되게 한다. 디스코드 아이디는 지우고, 지난 기록은
	 * '나간 팀원'으로 남긴다. 맡은 카드는 {@link MemberRemoved}를 받은 board가 담당 없음으로 바꾼다. 이미 나갔으면 조용히 끝난다.
	 */
	@Transactional
	public void removeMember(Caller caller, UUID teamId, UUID memberId) {
		caller.requireTeamKey(teamId);
		Member member = members.findById(memberId)
			.filter(m -> m.getTeamId().equals(teamId))
			.orElseThrow(() -> ApiException.notFound("팀원을 찾을 수 없습니다."));
		Instant now = clock.instant();
		boolean first = member.getRemovedAt() == null;
		member.remove(now);
		members.saveAndFlush(member);
		List<MemberKey> active = keys.findByMemberIdAndRevokedAtIsNull(memberId);
		active.forEach(k -> k.revoke(now));
		keys.flush();
		webSessions.deleteByMemberId(memberId);
		if (first) {
			audit.record(caller, AuditLog.Action.MEMBER_REMOVED, member.getName(), "팀원 내보내기");
			events.publishEvent(new MemberRemoved(teamId, memberId, now));
		}
		if (!active.isEmpty()) {
			audit.record(caller, AuditLog.Action.KEY_REVOKED, member.getName(), "팀원 내보내기로 개인 키 폐기");
		}
	}

	/** 팀 키를 다시 발급한다. 옛 팀 키는 바로 쓸 수 없고, 새 키 원문은 이 응답에서 한 번만 보인다. */
	@Transactional
	public TeamInfo.Created reissueTeamKey(Caller caller, UUID teamId) {
		caller.requireTeamKey(teamId);
		Team team = requireTeamExists(teamId);
		String teamKey = Keys.newTeamKey();
		team.changeTeamKeyHash(Keys.hash(teamKey));
		teams.saveAndFlush(team);
		webSessions.deleteTeamKeySessions(teamId);
		audit.record(caller, AuditLog.Action.TEAM_KEY_REISSUED, team.getName(), "옛 팀 키 폐기");
		return new TeamInfo.Created(team.getId(), team.getName(), team.getCreatedAt(), teamKey);
	}

	/** 연동 키 발급·재발급(팀 키 전용, ADR 0014). 옛 연동 키는 바로 401이 되고, 새 원문은 이 응답에서 한 번만 보인다. */
	@Transactional
	public TeamInfo.IntegrationKey issueIntegrationKey(Caller caller, UUID teamId) {
		caller.requireTeamKey(teamId);
		Team team = requireTeamExists(teamId);
		boolean had = team.getIntegrationKeyPrefix() != null;
		String raw = Keys.newIntegrationKey();
		Instant now = clock.instant();
		team.changeIntegrationKey(Keys.hash(raw), Keys.prefix(raw), now);
		teams.saveAndFlush(team);
		audit.record(caller, AuditLog.Action.INTEGRATION_KEY_ISSUED, "연동 키",
				had ? "재발급(옛 연동 키 폐기)" : "발급");
		return new TeamInfo.IntegrationKey(true, Keys.prefix(raw), now, raw);
	}

	/** 연동 키 폐기(팀 키 전용). 없어도 조용히 끝난다. */
	@Transactional
	public void revokeIntegrationKey(Caller caller, UUID teamId) {
		caller.requireTeamKey(teamId);
		Team team = requireTeamExists(teamId);
		boolean had = team.getIntegrationKeyPrefix() != null;
		team.changeIntegrationKey(null, null, null);
		teams.saveAndFlush(team);
		if (had) {
			audit.record(caller, AuditLog.Action.INTEGRATION_KEY_REVOKED, "연동 키", "폐기");
		}
	}

	/** 연동 키 상태(원문 없음, 팀 키 전용). */
	public TeamInfo.IntegrationKey integrationKey(Caller caller, UUID teamId) {
		caller.requireTeamKey(teamId);
		Team team = requireTeamExists(teamId);
		return new TeamInfo.IntegrationKey(team.getIntegrationKeyPrefix() != null, team.getIntegrationKeyPrefix(),
				team.getIntegrationKeyCreatedAt(), null);
	}

	/**
	 * 연동 키를 받는 두 곳(PR 요약 읽기, 리뷰 보내기)만 쓴다. 연동 키면 {@link Caller.Kind#INTEGRATION}, 아니면 {@link #resolve}와 같다.
	 */
	@Transactional
	public Caller resolveIntegration(String authorizationHeader) {
		String raw = bearer(authorizationHeader);
		if (raw.startsWith(Keys.INTEGRATION_PREFIX)) {
			return teams.findByIntegrationKeyHash(Keys.hash(raw))
				.filter(TeamService::active)
				.map(t -> new Caller(Caller.Kind.INTEGRATION, t.getId(), null, null))
				.orElseThrow(ApiException::unauthorized);
		}
		return resolve(authorizationHeader);
	}

	/** 삭제 예정이 아닌 팀. 삭제 예정 팀의 키는 모두 막는다. */
	private static boolean active(Team team) {
		return team.getDeletionScheduledAt() == null;
	}

	private boolean teamActive(UUID teamId) {
		return teams.findById(teamId).map(TeamService::active).orElse(false);
	}

	/** 다른 모듈(수집 전용 키 등)이 받은 팀이 삭제 예정이면 401로 막는다. */
	public void requireActiveTeam(UUID teamId) {
		if (!teamActive(teamId)) {
			throw ApiException.unauthorized();
		}
	}

	public TeamInfo team(UUID teamId) {
		Team team = requireTeamExists(teamId);
		return new TeamInfo(team.getId(), team.getName(), team.getCreatedAt());
	}

	/** 지금 팀원만(나간 팀원 제외). 지금 작업 중·겹침·알림·@부르기 대상에 쓴다. */
	public List<MemberInfo> activeMembers(UUID teamId) {
		return members(teamId).stream().filter(m -> !m.removed()).toList();
	}

	/** 나간 팀원까지 모두. 지난 기록의 이름과 '나간 팀원' 표시에 쓴다. */
	public List<MemberInfo> members(UUID teamId) {
		List<Member> list = members.findByTeamIdOrderByDisplayOrderAscCreatedAtAsc(teamId);
		if (list.isEmpty()) {
			return List.of();
		}
		Map<UUID, MemberKey> activeKeys = keys
			.findByMemberIdInAndRevokedAtIsNull(list.stream().map(Member::getId).toList())
			.stream()
			.collect(Collectors.toMap(MemberKey::getMemberId, Function.identity(), (a, b) -> b));
		return list.stream().map(m -> toInfo(m, activeKeys.get(m.getId()))).toList();
	}

	/**
	 * 웹 로그인: 키(팀 키·개인 키)를 확인하고 키가 아닌 새 세션 토큰을 돌려준다(ADR 0013). 토큰은 해시로만 저장한다.
	 * @throws ApiException 401 키가 올바르지 않을 때
	 */
	@Transactional
	public String login(String rawKey) {
		String raw = bearer(rawKey);
		if (raw.startsWith(Keys.SESSION_PREFIX)) {
			throw ApiException.unauthorized();
		}
		rejectScheduledTeam(raw);
		Caller caller = resolveKey(raw);
		Instant now = clock.instant();
		String token = Keys.newSessionToken();
		WebSession session;
		if (caller.isMember()) {
			UUID keyId = keys.findByKeyHashAndRevokedAtIsNull(Keys.hash(raw)).orElseThrow(ApiException::unauthorized).getId();
			session = new WebSession(Keys.hash(token), caller.teamId(), caller.memberId(), keyId, null, now,
					now.plus(SESSION_MAX_AGE));
		}
		else {
			session = new WebSession(Keys.hash(token), caller.teamId(), null, null, Keys.hash(raw), now,
					now.plus(SESSION_MAX_AGE));
		}
		session.markIpPrefix(AuditLog.ipPrefix(AuditLog.currentIp()));
		webSessions.save(session);
		return token;
	}

	/** 웹 로그인에서만: 삭제 예정 팀의 키면 무엇이 막혔는지 알려 준다(팀 키면 되살리기 안내 코드를 붙인다). */
	private void rejectScheduledTeam(String raw) {
		Optional<Team> team = Optional.empty();
		boolean teamKey = raw.startsWith(Keys.TEAM_PREFIX);
		if (teamKey) {
			team = teams.findByTeamKeyHash(Keys.hash(raw));
		}
		else if (!raw.startsWith(Keys.INTEGRATION_PREFIX)) {
			team = keys.findByKeyHashAndRevokedAtIsNull(Keys.hash(raw))
				.flatMap(k -> members.findById(k.getMemberId()))
				.flatMap(m -> teams.findById(m.getTeamId()));
		}
		team.filter(t -> !active(t)).ifPresent(t -> {
			String day = t.getDeletionScheduledAt().plus(DELETION_GRACE).atZone(java.time.ZoneId.of("Asia/Seoul"))
				.toLocalDate().toString();
			if (teamKey) {
				throw new ApiException(org.springframework.http.HttpStatus.UNAUTHORIZED,
						"이 팀은 삭제 예정이라 키가 막혔어요(" + day + " 뒤 실제로 지워져요). 팀 키로 되살릴 수 있어요.",
						"TEAM_DELETION_SCHEDULED");
			}
			throw new ApiException(org.springframework.http.HttpStatus.UNAUTHORIZED,
					"이 팀은 삭제 예정이라 키가 막혔어요. 팀장에게 물어봐 주세요.");
		});
	}

	/** 웹 로그아웃: 세션을 지운다. 없는 토큰이어도 조용히 끝난다. */
	@Transactional
	public void logout(String token) {
		if (token != null && token.startsWith(Keys.SESSION_PREFIX) && token.length() <= 200) {
			webSessions.deleteByTokenHash(Keys.hash(token));
		}
	}

	/**
	 * {@code Authorization: Bearer <key>} 헤더 값을 해석한다. 팀 키와 개인 키, 그리고 웹 세션 쿠키에서 옮겨 온 세션 토큰을 받는다.
	 * @throws ApiException 401 키가 없거나 올바르지 않을 때
	 */
	@Transactional
	public Caller resolve(String authorizationHeader) {
		String raw = bearer(authorizationHeader);
		if (raw.startsWith(Keys.SESSION_PREFIX)) {
			return resolveSession(raw);
		}
		return resolveKey(raw);
	}

	private Caller resolveSession(String token) {
		WebSession s = webSessions.findByTokenHash(Keys.hash(token)).orElseThrow(ApiException::unauthorized);
		Instant now = clock.instant();
		boolean alive = now.isBefore(s.getExpiresAt()) && now.isBefore(s.getLastUsedAt().plus(SESSION_IDLE));
		Caller caller = null;
		if (alive && s.getMemberId() != null) {
			caller = keys.findById(s.getMemberKeyId())
				.filter(k -> k.getRevokedAt() == null)
				.flatMap(k -> members.findInActiveTeam(k.getMemberId()))
				.map(m -> new Caller(Caller.Kind.MEMBER, m.getTeamId(), m.getId(), m.getName()))
				.orElse(null);
		}
		else if (alive) {
			caller = teams.findById(s.getTeamId())
				.filter(TeamService::active)
				.filter(t -> t.getTeamKeyHash().equals(s.getTeamKeyHash()))
				.map(t -> new Caller(Caller.Kind.TEAM, t.getId(), null, null))
				.orElse(null);
		}
		if (caller == null) {
			throw ApiException.unauthorized();
		}
		if (s.getLastUsedAt().isBefore(now.minusSeconds(60))) {
			s.touch(now);
		}
		return caller;
	}

	private Caller resolveKey(String raw) {
		if (raw.startsWith(Keys.INTEGRATION_PREFIX)) {
			// 연동 키는 PR 요약·리뷰 두 곳(resolveIntegration)에서만 받는다. 맞는 키면 403, 틀리면 401.
			teams.findByIntegrationKeyHash(Keys.hash(raw)).filter(TeamService::active).orElseThrow(ApiException::unauthorized);
			throw ApiException.forbidden("연동 키로는 PR 요약 읽기와 리뷰 보내기만 할 수 있습니다.");
		}
		if (raw.startsWith(Keys.TEAM_PREFIX)) {
			return teams.findByTeamKeyHash(Keys.hash(raw))
				.filter(TeamService::active)
				.map(t -> new Caller(Caller.Kind.TEAM, t.getId(), null, null))
				.orElseThrow(ApiException::unauthorized);
		}
		return keys.findByKeyHashAndRevokedAtIsNull(Keys.hash(raw))
			.flatMap(k -> members.findInActiveTeam(k.getMemberId()))
			.map(m -> new Caller(Caller.Kind.MEMBER, m.getTeamId(), m.getId(), m.getName()))
			.orElseThrow(ApiException::unauthorized);
	}

	/** 개인 키만 받는다(이벤트 전송, 세션 요약 저장용). */
	public Caller resolveMember(String authorizationHeader) {
		return resolve(authorizationHeader).requireMemberKey();
	}

	private static String bearer(String header) {
		if (header == null) {
			throw ApiException.unauthorized();
		}
		String value = header.strip();
		if (value.regionMatches(true, 0, "Bearer ", 0, 7)) {
			value = value.substring(7).strip();
		}
		if (value.isEmpty() || value.length() > 200) {
			throw ApiException.unauthorized();
		}
		return value;
	}

	private Team requireTeamExists(UUID teamId) {
		return teams.findById(teamId).orElseThrow(() -> ApiException.notFound("팀을 찾을 수 없습니다."));
	}

	private MemberInfo toInfo(Member m, MemberKey key) {
		boolean outdated = m.getKitSeenAt() != null && KitVersions.isOlder(m.getKitVersion(), latestKitVersion);
		return new MemberInfo(m.getId(), m.getTeamId(), m.getName(), m.getAgent(), m.getCreatedAt(),
				key == null ? null : key.getKeyPrefix(), key == null ? null : key.getCreatedAt(), m.getDiscordUserId(),
				m.getRemovedAt(), m.getKitVersion(), m.getKitSeenAt(), outdated, m.getGithubLogin());
	}

	/**
	 * 훅·확장이 보낸 키트 버전과 원문 공유 상태를 기억한다(ops/01). 버전이 없으면 옛 키트로 본다. 원문 공유가 앞 값과 달라지면(처음이면
	 * 켰을 때만) 감사 기록을 남긴다. 같은 값이면 1분에 한 번만 쓴다.
	 */
	@Transactional
	public void recordKit(Caller member, String kitVersion, Boolean sharePrompts) {
		member.requireMemberKey();
		Member m = members.findById(member.memberId()).orElse(null);
		if (m == null) {
			return;
		}
		Instant now = clock.instant();
		String version = KitVersions.clean(kitVersion);
		boolean sameVersion = java.util.Objects.equals(version, m.getKitVersion());
		if (!sameVersion || m.getKitSeenAt() == null || m.getKitSeenAt().isBefore(now.minusSeconds(60))) {
			m.seeKit(version, now);
		}
		if (sharePrompts != null) {
			boolean before = Boolean.TRUE.equals(m.getSharePrompts());
			boolean changed = m.getSharePrompts() == null ? sharePrompts : before != sharePrompts;
			if (!java.util.Objects.equals(m.getSharePrompts(), sharePrompts)) {
				m.changeSharePrompts(sharePrompts);
			}
			if (changed) {
				audit.record(member, AuditLog.Action.SHARE_PROMPTS_CHANGED, m.getName(),
						sharePrompts ? "원문 공유 켬" : "원문 공유 끔");
			}
		}
	}

	/** 팀 데이터 보관 정책(같은 팀이면 팀원도 볼 수 있다). */
	public TeamInfo.DataPolicy dataPolicy(Caller caller, UUID teamId) {
		caller.requireTeam(teamId);
		Team team = requireTeamExists(teamId);
		return policyOf(team);
	}

	private static TeamInfo.DataPolicy policyOf(Team team) {
		Instant at = team.getDeletionScheduledAt();
		return new TeamInfo.DataPolicy(team.getPromptRetentionDays(), at, at == null ? null : at.plus(DELETION_GRACE));
	}

	/** 원문 보존 기간 바꾸기(팀 키 전용): 30·90·180일 또는 {@code null}(무기한). */
	@Transactional
	public TeamInfo.DataPolicy changePromptRetention(Caller caller, UUID teamId, Integer days) {
		caller.requireTeamKey(teamId);
		if (days != null && !PROMPT_RETENTION_CHOICES.contains(days)) {
			throw ApiException.badRequest("원문 보존 기간은 30·90·180일 또는 무기한이에요.");
		}
		Team team = requireTeamExists(teamId);
		if (!java.util.Objects.equals(team.getPromptRetentionDays(), days)) {
			Integer before = team.getPromptRetentionDays();
			team.changePromptRetentionDays(days);
			teams.saveAndFlush(team);
			audit.record(caller, AuditLog.Action.PROMPT_RETENTION_CHANGED, "원문 보존 기간",
					retentionLabel(before) + " → " + retentionLabel(days));
		}
		return policyOf(team);
	}

	private static String retentionLabel(Integer days) {
		return days == null ? "무기한" : days + "일";
	}

	/** 원문 보존 기간을 정한 팀(삭제 예정 팀 제외)과 그 일수. 스케줄 작업이 쓴다. */
	public Map<UUID, Integer> promptRetentions() {
		return teams.findByPromptRetentionDaysIsNotNullAndDeletionScheduledAtIsNull()
			.stream()
			.collect(Collectors.toMap(Team::getId, Team::getPromptRetentionDays));
	}

	/**
	 * 팀 삭제 예정(팀 키 전용). 팀 이름을 그대로 넣어야 한다. 모든 키와 웹 로그인이 바로 막히고, 30일 안에 팀 키로 되살릴 수 있다.
	 * 이미 삭제 예정이면 그대로 둔다.
	 */
	@Transactional
	public TeamInfo.DataPolicy scheduleDeletion(Caller caller, UUID teamId, String confirmName) {
		caller.requireTeamKey(teamId);
		Team team = requireTeamExists(teamId);
		if (confirmName == null || !team.getName().equals(confirmName.strip())) {
			throw ApiException.badRequest("팀 이름이 맞지 않아요. 팀 이름을 그대로 입력해 주세요.");
		}
		if (team.getDeletionScheduledAt() == null) {
			Instant now = clock.instant();
			audit.record(caller, AuditLog.Action.TEAM_DELETION_SCHEDULED, team.getName(),
					"30일 뒤 실제 삭제, 그동안 모든 키 막음");
			team.scheduleDeletion(now);
			teams.saveAndFlush(team);
			webSessions.deleteByTeamId(teamId);
		}
		return policyOf(team);
	}

	/**
	 * 삭제 예정 팀 되살리기. 삭제 예정 팀의 키는 모든 API에서 막히므로 팀 키를 본문으로 한 번 받는다(로그인처럼). 키가 다시 쓰인다.
	 * @throws ApiException 401 팀 키가 아니거나 틀렸을 때
	 */
	@Transactional
	public TeamInfo restore(String rawTeamKey) {
		String raw = bearer(rawTeamKey);
		if (!raw.startsWith(Keys.TEAM_PREFIX)) {
			throw ApiException.unauthorized();
		}
		Team team = teams.findByTeamKeyHash(Keys.hash(raw)).orElseThrow(ApiException::unauthorized);
		if (team.getDeletionScheduledAt() != null) {
			team.scheduleDeletion(null);
			teams.saveAndFlush(team);
			audit.record(new Caller(Caller.Kind.TEAM, team.getId(), null, null), AuditLog.Action.TEAM_RESTORED,
					team.getName(), "삭제 예정 취소, 키 다시 쓰임");
		}
		return new TeamInfo(team.getId(), team.getName(), team.getCreatedAt());
	}

	/** 삭제 예정으로 둔 지 30일이 지난 팀(스케줄 작업이 실제로 지운다). */
	public List<UUID> teamsDueForDeletion() {
		return teams.findByDeletionScheduledAtLessThanEqual(clock.instant().minus(DELETION_GRACE))
			.stream()
			.map(Team::getId)
			.toList();
	}

	/** 개인 키 주인이 자기 디스코드 사용자 아이디(17~20자리 숫자)를 넣거나 지운다({@code null}·빈 값이면 지움). */
	@Transactional
	public MemberInfo changeOwnDiscordId(Caller caller, String discordUserId) {
		caller.requireMemberKey();
		String id = discordUserId == null || discordUserId.isBlank() ? null : discordUserId.strip();
		if (id != null && !id.matches("\\d{17,20}")) {
			throw ApiException.badRequest("디스코드 사용자 아이디는 17~20자리 숫자예요. (개발자 모드 → 사용자 오른쪽 클릭 → ID 복사)");
		}
		Member member = members.findById(caller.memberId()).orElseThrow(() -> ApiException.notFound("팀원을 찾을 수 없습니다."));
		member.changeDiscordUserId(id);
		return members(member.getTeamId()).stream().filter(m -> m.id().equals(member.getId())).findFirst().orElseThrow();
	}


	/** 개인 키 주인의 AI별 작업 모델(본인 것만). 팀 키·연동 키는 403. */
	public AgentModels ownModels(Caller caller) {
		caller.requireMemberKey();
		Member member = members.findById(caller.memberId()).orElseThrow(() -> ApiException.notFound("팀원을 찾을 수 없습니다."));
		return view(member);
	}

	private static AgentModels view(Member member) {
		String frequency = member.getSummaryFrequency() == null ? AgentModels.EVERY : member.getSummaryFrequency();
		String unit = member.getActivityUnit() == null ? AgentModels.MINUTE : member.getActivityUnit();
		return new AgentModels(member.getClaudeModel(), member.getClaudeEffort(), member.getCodexModel(),
				member.getCodexEffort(), member.getAgyModel(), frequency, unit, member.getGithubLogin());
	}

	/** 개인 키 주인이 자기 AI별 작업 모델을 바꾼다. 빈 값은 '내 기본값 따름'({@code null})으로 저장한다. */
	@Transactional
	public AgentModels changeOwnModels(Caller caller, AgentModels requested) {
		caller.requireMemberKey();
		AgentModels models = (requested == null ? AgentModels.EMPTY : requested).normalized();
		Member member = members.findById(caller.memberId()).orElseThrow(() -> ApiException.notFound("팀원을 찾을 수 없습니다."));
		member.changeModels(models.claudeCode(), models.claudeCodeEffort(), models.codex(), models.codexEffort(),
				models.antigravity());
		if (models.summaryFrequency() != null) {
			member.changeSummaryFrequency(models.summaryFrequency());
		}
		if (models.activityUnit() != null) {
			member.changeActivityUnit(models.activityUnit());
		}
		if (models.githubLogin() != null) {
			member.changeGithubLogin(models.githubLogin());
		}
		return view(member);
	}

	/** 팀원별 활동 시각 공개 단위(분). 모두 하루다. 세션·기록 화면이 다른 팀원에게 시각을 묶어 보여 줄 때 쓴다. */
	public Map<UUID, Integer> activityUnitMinutes(UUID teamId) {
		return memberDirectory(teamId).activityUnits();
	}

	/**
	 * 세션 목록용 팀원 이름(나간 팀원 포함)과 활동 시각 공개 단위(분, 모두 하루)를 한 번의 조회로. 세션 목록·상세의
	 * 쿼리 수가 팀원 수에 따라 늘지 않게 한다.
	 */
	public MemberDirectory memberDirectory(UUID teamId) {
		Map<UUID, String> names = new java.util.HashMap<>();
		Map<UUID, Integer> units = new java.util.HashMap<>();
		for (Member m : members.findByTeamIdOrderByDisplayOrderAscCreatedAtAsc(teamId)) {
			names.put(m.getId(), m.getName());
			// 팀원이 예전에 고른 단위(member.activity_unit)와 상관없이 모두 날짜만 보여 준다.
			units.put(m.getId(), dev.teamai.common.ActivityTime.DAY_MINUTES);
		}
		return new MemberDirectory(names, units);
	}

	public record MemberDirectory(Map<UUID, String> names, Map<UUID, Integer> activityUnits) {
	}

}
