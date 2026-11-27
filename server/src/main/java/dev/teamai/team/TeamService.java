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

	public static final Set<String> AGENTS = Set.of("claude-code", "codex", "antigravity");

	private final TeamRepository teams;

	private final MemberRepository members;

	private final MemberKeyRepository keys;

	/** 웹 세션은 만든 뒤 14일이면 끝난다. */
	public static final Duration SESSION_MAX_AGE = Duration.ofDays(14);

	/** 웹 세션은 7일 동안 안 쓰면 끝난다. */
	public static final Duration SESSION_IDLE = Duration.ofDays(7);

	private final WebSessionRepository webSessions;

	private final Clock clock;

	TeamService(TeamRepository teams, MemberRepository members, MemberKeyRepository keys,
			WebSessionRepository webSessions, Optional<Clock> clock) {
		this.teams = teams;
		this.members = members;
		this.keys = keys;
		this.webSessions = webSessions;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	@Transactional
	public TeamInfo.Created createTeam(String name) {
		String teamKey = Keys.newTeamKey();
		Team team = teams.save(new Team(name.strip(), Keys.hash(teamKey), clock.instant()));
		return new TeamInfo.Created(team.getId(), team.getName(), team.getCreatedAt(), teamKey);
	}

	@Transactional
	public MemberInfo addMember(UUID teamId, String name, String agent) {
		requireTeamExists(teamId);
		if (!AGENTS.contains(agent)) {
			throw ApiException.badRequest("agent는 " + AGENTS + " 중 하나여야 합니다.");
		}
		if (members.existsByTeamIdAndName(teamId, name.strip())) {
			throw ApiException.badRequest("같은 이름의 팀원이 이미 있습니다.");
		}
		Member member = members.save(new Member(teamId, name.strip(), agent, clock.instant()));
		return toInfo(member, null);
	}

	/** 새 키를 발급하고 기존 키는 폐기한다. 원문은 이 응답에서 한 번만 보인다. */
	@Transactional
	public TeamInfo.IssuedKey issueKey(UUID teamId, UUID memberId) {
		Member member = members.findById(memberId)
			.filter(m -> m.getTeamId().equals(teamId))
			.orElseThrow(() -> ApiException.notFound("팀원을 찾을 수 없습니다."));
		Instant now = clock.instant();
		keys.findByMemberIdAndRevokedAtIsNull(memberId).forEach(k -> k.revoke(now));
		keys.flush();
		webSessions.deleteByMemberId(memberId);
		String raw = Keys.newMemberKey();
		keys.save(new MemberKey(memberId, Keys.hash(raw), Keys.prefix(raw), now));
		return new TeamInfo.IssuedKey(member.getId(), member.getName(), raw, now);
	}

	/** 팀 키를 다시 발급한다. 옛 팀 키는 바로 쓸 수 없고, 새 키 원문은 이 응답에서 한 번만 보인다. */
	@Transactional
	public TeamInfo.Created reissueTeamKey(UUID teamId) {
		Team team = requireTeamExists(teamId);
		String teamKey = Keys.newTeamKey();
		team.changeTeamKeyHash(Keys.hash(teamKey));
		teams.saveAndFlush(team);
		webSessions.deleteTeamKeySessions(teamId);
		return new TeamInfo.Created(team.getId(), team.getName(), team.getCreatedAt(), teamKey);
	}

	/** 연동 키 발급·재발급(팀 키 전용, ADR 0014). 옛 연동 키는 바로 401이 되고, 새 원문은 이 응답에서 한 번만 보인다. */
	@Transactional
	public TeamInfo.IntegrationKey issueIntegrationKey(Caller caller, UUID teamId) {
		caller.requireTeamKey(teamId);
		Team team = requireTeamExists(teamId);
		String raw = Keys.newIntegrationKey();
		Instant now = clock.instant();
		team.changeIntegrationKey(Keys.hash(raw), Keys.prefix(raw), now);
		teams.saveAndFlush(team);
		return new TeamInfo.IntegrationKey(true, Keys.prefix(raw), now, raw);
	}

	/** 연동 키 폐기(팀 키 전용). 없어도 조용히 끝난다. */
	@Transactional
	public void revokeIntegrationKey(Caller caller, UUID teamId) {
		caller.requireTeamKey(teamId);
		Team team = requireTeamExists(teamId);
		team.changeIntegrationKey(null, null, null);
		teams.saveAndFlush(team);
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
				.map(t -> new Caller(Caller.Kind.INTEGRATION, t.getId(), null, null))
				.orElseThrow(ApiException::unauthorized);
		}
		return resolve(authorizationHeader);
	}

	public TeamInfo team(UUID teamId) {
		Team team = requireTeamExists(teamId);
		return new TeamInfo(team.getId(), team.getName(), team.getCreatedAt());
	}

	public List<MemberInfo> members(UUID teamId) {
		List<Member> list = members.findByTeamIdOrderByCreatedAtAsc(teamId);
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
	 * 웹 로그인: 키(팀 키·기록 키)를 확인하고 키가 아닌 새 세션 토큰을 돌려준다(ADR 0013). 토큰은 해시로만 저장한다.
	 * @throws ApiException 401 키가 올바르지 않을 때
	 */
	@Transactional
	public String login(String rawKey) {
		String raw = bearer(rawKey);
		if (raw.startsWith(Keys.SESSION_PREFIX)) {
			throw ApiException.unauthorized();
		}
		Caller caller = resolveKey(raw);
		Instant now = clock.instant();
		String token = Keys.newSessionToken();
		if (caller.isMember()) {
			UUID keyId = keys.findByKeyHashAndRevokedAtIsNull(Keys.hash(raw)).orElseThrow(ApiException::unauthorized).getId();
			webSessions.save(new WebSession(Keys.hash(token), caller.teamId(), caller.memberId(), keyId, null, now,
					now.plus(SESSION_MAX_AGE)));
		}
		else {
			webSessions.save(new WebSession(Keys.hash(token), caller.teamId(), null, null, Keys.hash(raw), now,
					now.plus(SESSION_MAX_AGE)));
		}
		return token;
	}

	/** 웹 로그아웃: 세션을 지운다. 없는 토큰이어도 조용히 끝난다. */
	@Transactional
	public void logout(String token) {
		if (token != null && token.startsWith(Keys.SESSION_PREFIX) && token.length() <= 200) {
			webSessions.deleteByTokenHash(Keys.hash(token));
		}
	}

	/**
	 * {@code Authorization: Bearer <key>} 헤더 값을 해석한다. 팀 키와 기록 키, 그리고 웹 세션 쿠키에서 옮겨 온 세션 토큰을 받는다.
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
				.flatMap(k -> members.findById(k.getMemberId()))
				.map(m -> new Caller(Caller.Kind.MEMBER, m.getTeamId(), m.getId(), m.getName()))
				.orElse(null);
		}
		else if (alive) {
			caller = teams.findById(s.getTeamId())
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
			teams.findByIntegrationKeyHash(Keys.hash(raw)).orElseThrow(ApiException::unauthorized);
			throw ApiException.forbidden("연동 키로는 PR 요약 읽기와 리뷰 보내기만 할 수 있습니다.");
		}
		if (raw.startsWith(Keys.TEAM_PREFIX)) {
			return teams.findByTeamKeyHash(Keys.hash(raw))
				.map(t -> new Caller(Caller.Kind.TEAM, t.getId(), null, null))
				.orElseThrow(ApiException::unauthorized);
		}
		return keys.findByKeyHashAndRevokedAtIsNull(Keys.hash(raw))
			.flatMap(k -> members.findById(k.getMemberId()))
			.map(m -> new Caller(Caller.Kind.MEMBER, m.getTeamId(), m.getId(), m.getName()))
			.orElseThrow(ApiException::unauthorized);
	}

	/** 기록 키만 받는다(이벤트 전송, 세션 요약 저장용). */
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

	private static MemberInfo toInfo(Member m, MemberKey key) {
		return new MemberInfo(m.getId(), m.getTeamId(), m.getName(), m.getAgent(), m.getCreatedAt(),
				key == null ? null : key.getKeyPrefix(), key == null ? null : key.getCreatedAt(), m.getDiscordUserId());
	}

	/** 기록 키 주인이 자기 디스코드 사용자 아이디(17~20자리 숫자)를 넣거나 지운다({@code null}·빈 값이면 지움). */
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

}
