package dev.teamai.ingest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.validation.Validator;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.common.ActivityTime;
import dev.teamai.common.SecretMasker;
import dev.teamai.ingest.internal.AgentEvent;
import dev.teamai.ingest.internal.AgentEventRepository;
import dev.teamai.team.Caller;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamService;

/** ingest 모듈의 공개 API: 이벤트 저장과 조회. */
@Service
@Transactional(readOnly = true)
public class EventService {

	static final int MAX_PROMPT = 20_000;

	static final int MAX_TEXT = 1_000;

	static final int MAX_RULE_CONTENT = 64 * 1024;

	private static final List<String> KNOWN_AGENTS = List.of("claude-code", "codex", "antigravity");

	private final AgentEventRepository events;

	private final ApplicationEventPublisher publisher;

	private final Validator validator;

	private final Clock clock;

	private final TeamService teams;

	EventService(AgentEventRepository events, ApplicationEventPublisher publisher, Validator validator,
			Optional<Clock> clock, TeamService teams) {
		this.teams = teams;
		this.events = events;
		this.publisher = publisher;
		this.validator = validator;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	public record Result(int accepted, int duplicates, int rejected) {
	}

	/**
	 * 개인 키로 들어온 이벤트를 저장한다. 같은 eventId는 한 번만 저장한다(아웃박스 재전송 대비). 형식이 틀린 이벤트는 건너뛰고
	 * rejected로 센다.
	 */
	@Transactional
	public Result ingest(Caller member, List<IncomingEvent> incoming) {
		member.requireMemberKey();
		int accepted = 0;
		int duplicates = 0;
		int rejected = 0;
		Instant now = clock.instant();
		IncomingEvent kit = null;
		for (IncomingEvent e : incoming) {
			if (e == null || !validator.validate(e).isEmpty()) {
				rejected++;
				continue;
			}
			// 키트 버전: 묶음의 마지막 이벤트가 지금 키트다(아웃박스의 옛 이벤트가 앞에 온다). 버전 없는 IntelliJ 이벤트는 키트 판정에 쓰지 않는다.
			if (e.kitVersion() != null || !"intellij".equals(e.agent())) {
				kit = e;
			}
			if (events.existsByMemberIdAndClientEventId(member.memberId(), e.eventId())) {
				duplicates++;
				continue;
			}
			boolean diagnostic = "SetupCheck".equals(e.event());
			AgentEvent saved = events.save(new AgentEvent(member.teamId(), member.memberId(), e.eventId(),
					diagnostic ? "setup-check" : e.sessionId(), e.event(), diagnostic ? "other" : eventAgent(e), occurredAt(e.occurredAt(), now), now,
					diagnostic ? null : clean(e.toolName(), 100), diagnostic ? null : repoRelativePath(e.filePath(), MAX_TEXT),
					diagnostic ? null : clean(e.testCommand(), MAX_TEXT), diagnostic ? null : e.testResult(),
					diagnostic ? null : detail(e), prompt(e)));
			if (diagnostic) {
				accepted++;
				continue;
			}
			publisher.publishEvent(new AgentEventRecorded(saved.getId(), saved.getTeamId(), saved.getMemberId(),
					saved.getSessionId(), saved.getEventType(), saved.getAgent(), saved.getOccurredAt(),
					saved.getToolName(), saved.getFilePath(), saved.getTestCommand(), saved.getTestResult(),
					changedFiles(e), cardId(e), overlapContinuedCards(e), archCheck(e), commit(e), branch(e)));
			List<RuleFilesReported.File> rules = ruleFiles(e);
			if (!rules.isEmpty()) {
				publisher.publishEvent(new RuleFilesReported(saved.getTeamId(), saved.getMemberId(),
						member.memberName(), saved.getOccurredAt(), rules));
			}
			accepted++;
		}
		if (kit != null) {
			teams.recordKit(member, kit.kitVersion(), kit.sharePrompts());
		}
		return new Result(accepted, duplicates, rejected);
	}

	/** 원문 보존 기간이 지난 원문을 지운다(이벤트는 남긴다, ops/01). 지운 원문 수를 돌려준다. */
	@Transactional
	public int clearPromptsBefore(UUID teamId, Instant cutoff) {
		return events.clearPromptsBefore(teamId, cutoff);
	}

	/** 내 키로 보낸 최근 이벤트(기록 연결 확인용). 본인 조회이므로 원문도 포함한다. */
	public List<EventView> recentForMember(UUID memberId, int limit) {
		return events.findByMemberIdOrderByReceivedAtDesc(memberId, Limit.of(Math.clamp(limit, 1, 200)))
			.stream()
			.map(AgentEvent::toView)
			.toList();
	}

	/** 세션 하나의 이벤트(시간순). 원문 공유를 켠 이벤트에는 마스킹된 원문이 포함된다. */
	public List<EventView> forSession(UUID memberId, String sessionId) {
		return events.findByMemberIdAndSessionIdAndEventTypeNotOrderByOccurredAtAscReceivedAtAsc(memberId, sessionId, "SetupCheck")
			.stream()
			.map(AgentEvent::toView)
			.toList();
	}

	/** 수신 시각만 조회하며, 팀원 요청에는 본인 행만 포함한다. */
	public List<RecordStatus> recordStatus(Caller caller, List<MemberInfo> members) {
		return recordStatus(caller, members, Map.of());
	}

	/**
	 * {@code units}: 팀원별 활동 시각 공개 단위(분). 팀 키로 볼 때 그 단위를 고른 팀원의 수신 시각은 단위의 시작 시각으로 묶는다
	 * (팀원 요청은 본인 행만이라 그대로).
	 */
	public List<RecordStatus> recordStatus(Caller caller, List<MemberInfo> members, Map<UUID, Integer> units) {
		List<UUID> memberIds = members.stream()
			.filter(member -> !caller.isMember() || caller.isMember(member.id()))
			.map(MemberInfo::id)
			.toList();
		if (memberIds.isEmpty()) {
			return List.of();
		}
		Map<UUID, Map<String, Instant>> receipts = events.recordReceipts(caller.teamId(), memberIds)
			.stream()
			.collect(Collectors.groupingBy(AgentEventRepository.Receipt::getMemberId,
					Collectors.toMap(AgentEventRepository.Receipt::getSignal, AgentEventRepository.Receipt::getReceivedAt)));
		return memberIds.stream()
			.map(memberId -> {
				var times = receipts.getOrDefault(memberId, Map.of());
				int unit = caller.isMember(memberId) ? 0 : units.getOrDefault(memberId, 0);
				return new RecordStatus(memberId, ActivityTime.floor(times.get("diagnostic"), unit),
						ActivityTime.floor(times.get("git"), unit), ActivityTime.floor(times.get("intellij"), unit),
						ActivityTime.floor(times.get("ai"), unit), ActivityTime.floor(times.get("unknown"), unit));
			})
			.toList();
	}

	public record RecordStatus(UUID memberId, Instant diagnosticAt, Instant gitAt, Instant intellijAt,
			Instant aiAt, Instant unknownAt) {
	}

	private static String eventAgent(IncomingEvent e) {
		if (!AgentEventRecorded.HUMAN_WORK.equals(e.event())) {
			return agent(e.agent());
		}
		if ("git".equals(e.agent()) && "git-human-work".equals(e.sessionId())
				&& ("git-hook".equals(e.source()) || e.commit() != null
						|| (e.changedFiles() != null && !e.changedFiles().isEmpty()))) {
			return "git";
		}
		if ("intellij".equals(e.agent()) && "ide-editing".equals(e.sessionId())) {
			return "intellij";
		}
		return "other";
	}

	private static String agent(String agent) {
		if (agent == null || agent.isBlank()) {
			return "claude-code";
		}
		String normalized = agent.strip().toLowerCase(Locale.ROOT);
		return KNOWN_AGENTS.contains(normalized) ? normalized : "other";
	}

	private static Instant occurredAt(Instant occurredAt, Instant now) {
		if (occurredAt == null || occurredAt.isAfter(now.plus(Duration.ofMinutes(5)))) {
			return now;
		}
		return occurredAt;
	}

	private static String clean(String value, int max) {
		if (value == null || value.isBlank()) {
			return null;
		}
		return SecretMasker.maskAndTruncate(value.strip(), max);
	}

	private static String detail(IncomingEvent e) {
		String value = e.source() != null ? e.source() : e.reason();
		return clean(value, 100);
	}

	/** 원문은 UserPromptSubmit에서, 클라이언트가 명시적으로 보냈을 때만 저장한다. 서버에서 한 번 더 가린다. */
	private static String prompt(IncomingEvent e) {
		if (!AgentEventRecorded.USER_PROMPT_SUBMIT.equals(e.event()) || e.prompt() == null || e.prompt().isBlank()) {
			return null;
		}
		return SecretMasker.maskAndTruncate(e.prompt(), MAX_PROMPT);
	}

	/**
	 * 저장소 안의 상대 경로만 남기고 바깥 경로(절대 경로, 상위 이동 등)는 버린다. 상대 경로 조각이 비밀 토큰으로 오인되지 않도록
	 * {@link SecretMasker}는 거치지 않는다.
	 */
	private static String repoRelativePath(String value, int max) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String p = value.replace("\r", "").replace("\n", "").replace("\0", "").strip().replace('\\', '/');
		while (p.startsWith("./")) {
			p = p.substring(2);
		}
		p = p.replaceAll("/+", "/");
		if (p.isEmpty() || ".".equals(p) || "..".equals(p) || p.startsWith("/") || p.startsWith("~")
				|| p.startsWith("../") || p.endsWith("/..") || p.contains("/../")
				|| (p.length() >= 2 && Character.isLetter(p.charAt(0)) && p.charAt(1) == ':')) {
			return null;
		}
		return p.length() <= max ? p : p.substring(0, max - 1) + "…";
	}

	private static List<String> changedFiles(IncomingEvent e) {
		if ((!AgentEventRecorded.STOP.equals(e.event()) && !AgentEventRecorded.SESSION_END.equals(e.event())
				&& !AgentEventRecorded.HUMAN_WORK.equals(e.event()))
				|| e.changedFiles() == null) {
			return null;
		}
		return e.changedFiles()
			.stream()
			.map(path -> repoRelativePath(path, MAX_TEXT))
			.filter(path -> path != null && !path.isBlank())
			.distinct()
			.toList();
	}

	/** 저장소 안 경로만 남기고, 내용은 서버에서 한 번 더 가리고 64KB로 자른다. */
	private static List<RuleFilesReported.File> ruleFiles(IncomingEvent e) {
		if (e.ruleFiles() == null) {
			return List.of();
		}
		return e.ruleFiles().stream().map(f -> {
			String path = repoRelativePath(f.path(), MAX_TEXT);
			if (path == null) {
				return null;
			}
			String raw = f.content() == null ? "" : f.content();
			boolean cut = Boolean.TRUE.equals(f.truncated()) || raw.length() > MAX_RULE_CONTENT;
			String content = SecretMasker
				.mask(raw.length() > MAX_RULE_CONTENT ? raw.substring(0, MAX_RULE_CONTENT) : raw);
			return new RuleFilesReported.File(path, content == null ? "" : content, cut);
		}).filter(f -> f != null).toList();
	}

	/** 커밋은 HumanWork 이벤트에서만 받는다. 메시지·브랜치는 서버에서 한 번 더 가리고 자른다. */
	/** 카드 ID 없이 열린 AI 세션의 브랜치. SessionStart·Stop에서만 받는다. */
	private static String branch(IncomingEvent e) {
		if (!AgentEventRecorded.SESSION_START.equals(e.event()) && !AgentEventRecorded.STOP.equals(e.event())) {
			return null;
		}
		return clean(e.branch(), 200);
	}

	private static AgentEventRecorded.Commit commit(IncomingEvent e) {
		if (!AgentEventRecorded.HUMAN_WORK.equals(e.event()) || e.commit() == null) {
			return null;
		}
		IncomingEvent.Commit c = e.commit();
		String message = c.message() == null ? null : c.message().lines().findFirst().orElse(null);
		List<String> files = c.files() == null ? List.of()
				: c.files()
					.stream()
					.map(path -> repoRelativePath(path, MAX_TEXT))
					.filter(path -> path != null && !path.isBlank())
					.distinct()
					.toList();
		return new AgentEventRecorded.Commit(c.hash().toLowerCase(Locale.ROOT), clean(message, 300),
				clean(c.branch(), 200), files);
	}

	/** 검사 결과는 ArchCheck 이벤트에서만 받는다. 요약은 서버에서 한 번 더 가리고 500자로 자른다. */
	private static AgentEventRecorded.ArchCheck archCheck(IncomingEvent e) {
		if (!AgentEventRecorded.ARCH_CHECK.equals(e.event()) || e.archCheck() == null) {
			return null;
		}
		IncomingEvent.ArchCheck a = e.archCheck();
		return new AgentEventRecorded.ArchCheck(a.result(), clean(a.summary(), 500),
				a.durationMs() == null ? 0 : a.durationMs(), "failed".equals(a.result()) ? a.kind() : null);
	}

	private static List<UUID> overlapContinuedCards(IncomingEvent e) {
		if (!AgentEventRecorded.POST_TOOL_USE.equals(e.event()) || e.overlapContinuedCards() == null) {
			return List.of();
		}
		return e.overlapContinuedCards().stream().map(EventService::uuidOrNull).filter(id -> id != null).distinct()
			.toList();
	}

	private static UUID uuidOrNull(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return UUID.fromString(raw.strip());
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	private static UUID cardId(IncomingEvent e) {
		if (!AgentEventRecorded.SESSION_START.equals(e.event()) || e.cardId() == null || e.cardId().isBlank()) {
			return null;
		}
		try {
			return UUID.fromString(e.cardId().strip());
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

}
