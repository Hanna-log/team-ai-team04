package dev.teamai.team;

import java.time.Clock;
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

/** team 모듈의 공개 API. 다른 모듈은 이 클래스와 같은 패키지의 레코드만 쓴다. */
@Service
@Transactional(readOnly = true)
public class TeamService {

	public static final Set<String> AGENTS = Set.of("claude-code", "codex", "antigravity");

	private final TeamRepository teams;

	private final MemberRepository members;

	private final MemberKeyRepository keys;

	private final Clock clock;

	TeamService(TeamRepository teams, MemberRepository members, MemberKeyRepository keys, Optional<Clock> clock) {
		this.teams = teams;
		this.members = members;
		this.keys = keys;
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
		return new TeamInfo.Created(team.getId(), team.getName(), team.getCreatedAt(), teamKey);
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
	 * {@code Authorization: Bearer <key>} 헤더 값을 해석한다. 팀 키와 기록 키를 모두 받는다.
	 * @throws ApiException 401 키가 없거나 올바르지 않을 때
	 */
	public Caller resolve(String authorizationHeader) {
		String raw = bearer(authorizationHeader);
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
