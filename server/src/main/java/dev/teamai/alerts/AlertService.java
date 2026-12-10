package dev.teamai.alerts;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import dev.teamai.alerts.AlertMessages.Person;
import dev.teamai.alerts.internal.AlertSetting;
import dev.teamai.alerts.internal.AlertSettingRepository;
import dev.teamai.board.CardCommentMentioned;
import dev.teamai.board.OverlapTargets;
import dev.teamai.common.ApiException;
import dev.teamai.digest.DigestService;
import dev.teamai.digest.DiscordWebhook;
import dev.teamai.ingest.AgentEventRecorded;
import dev.teamai.rules.RuleChangePending;
import dev.teamai.session.SessionFilesSettled;
import dev.teamai.session.SessionService;
import dev.teamai.session.SessionViews;
import dev.teamai.team.Caller;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamService;

/**
 * 실시간 디스코드 알림. 수집 트랜잭션이 커밋된 뒤 별도 스레드에서 계산·전송해서 수집 API를 늦추지 않는다. 실패하면 로그만 남기고 정해진
 * 횟수만 다시 시도한 뒤 포기한다. 같은 두 사람·같은 파일(또는 카드) 겹침은 {@link #OVERLAP_REPEAT} 안에 한 번만 보낸다.
 */
@Service
public class AlertService implements DisposableBean {

	public static final Duration OVERLAP_REPEAT = Duration.ofHours(2);

	/** 규칙 승인 요청·검사 실패는 버전·세션마다 한 번이면 충분하다. */
	private static final Duration ONCE = Duration.ofDays(3650);

	private static final String IDE_EDITING_SESSION = "ide-editing";

	private static final Logger log = LoggerFactory.getLogger(AlertService.class);

	private final AlertSettingRepository settings;

	private final DigestService digests;

	private final DiscordWebhook webhook;

	private final DiscordBot bot;

	private final TeamService teams;

	private final SessionService sessions;

	private final OverlapTargets overlaps;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final String webUrl;

	private final List<Long> retryDelaysMs;

	private final ThreadPoolTaskExecutor executor;

	AlertService(AlertSettingRepository settings, DigestService digests, DiscordWebhook webhook, DiscordBot bot,
			TeamService teams,
			SessionService sessions, OverlapTargets overlaps, TransactionTemplate tx, Optional<Clock> clock,
			@Value("${teamai.web-url:}") String webUrl,
			@Value("${teamai.alerts.retry-delays-ms:2000,10000}") String retryDelays) {
		this.settings = settings;
		this.digests = digests;
		this.webhook = webhook;
		this.bot = bot;
		this.teams = teams;
		this.sessions = sessions;
		this.overlaps = overlaps;
		this.tx = tx;
		this.clock = clock.orElse(Clock.systemUTC());
		String w = webUrl == null ? "" : webUrl.strip();
		this.webUrl = w.isEmpty() ? null : (w.endsWith("/") ? w.substring(0, w.length() - 1) : w);
		this.retryDelaysMs = Arrays.stream(retryDelays.split(",")).map(String::strip).filter(s -> !s.isEmpty())
			.map(Long::parseLong).toList();
		this.executor = new ThreadPoolTaskExecutor();
		executor.setCorePoolSize(2);
		executor.setMaxPoolSize(2);
		executor.setQueueCapacity(1000);
		executor.setThreadNamePrefix("teamai-alert-");
		executor.initialize();
	}

	@Override
	public void destroy() {
		executor.shutdown();
	}

	// ---- 설정 (팀 키 전용) ----

	public AlertSettingView setting(Caller caller, UUID teamId) {
		caller.requireTeamKey(teamId);
		return view(teamId, settings.findById(teamId).orElse(new AlertSetting(teamId, clock.instant())));
	}

	public AlertSettingView save(Caller caller, UUID teamId, Boolean overlap, Boolean rules, Boolean check) {
		return save(caller, teamId, overlap, rules, check, null);
	}

	public AlertSettingView save(Caller caller, UUID teamId, Boolean overlap, Boolean rules, Boolean check,
			Boolean mention) {
		caller.requireTeamKey(teamId);
		AlertSetting saved = tx.execute(st -> {
			AlertSetting s = settings.findById(teamId).orElseGet(() -> new AlertSetting(teamId, clock.instant()));
			s.update(overlap, rules, check, mention, clock.instant());
			return settings.save(s);
		});
		return view(teamId, saved);
	}

	/** '알림 시험 보내기': 지금 한 번 보낸다. 실패하면 502. */
	public void sendTest(Caller caller, UUID teamId) {
		caller.requireTeamKey(teamId);
		String url = digests.webhookUrl(teamId)
			.orElseThrow(() -> ApiException.badRequest("먼저 매일 진행 요약에서 디스코드 웹훅 주소를 저장해 주세요."));
		try {
			webhook.send(url, "🔔 " + teams.team(teamId).name() + " 실시간 알림 시험이에요. 겹침·규칙 승인 요청·검사 실패를 여기로 보내요."
					+ (webUrl == null ? "" : "\n" + webUrl + "/?tab=now"), List.of());
		}
		catch (RuntimeException e) {
			log.warn("실시간 알림 시험 보내기 실패 team={}: {}", teamId, e.getClass().getSimpleName());
			throw new ApiException(HttpStatus.BAD_GATEWAY, "디스코드로 보내지 못했습니다. 웹훅 주소를 확인해 주세요.");
		}
	}

	private AlertSettingView view(UUID teamId, AlertSetting s) {
		return new AlertSettingView(s.isOverlapEnabled(), s.isRulesEnabled(), s.isCheckEnabled(),
				s.isMentionEnabled(), digests.webhookUrl(teamId).isPresent());
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	void on(CardCommentMentioned e) {
		background(() -> mentioned(e));
	}

	/**
	 * 카드 댓글의 @이름: 불린 팀원마다 한 메시지, 댓글 앞부분과 카드 링크.
	 * <ul>
	 * <li>{@code @이름}: 봇이 켜져 있고 디스코드 아이디가 있으면 그 사람에게만 1:1 메시지(DM). 봇이 없거나 아이디가 없거나 DM이 실패하면
	 * 지금처럼 팀 채널에 그 사람을 불러 올린다.</li>
	 * <li>{@code @전체}: 팀 채널에 한 번, 쓴 사람을 뺀 팀원을 모두 부른다(디스코드 서버 전체 {@code @everyone}은 쓰지 않는다).</li>
	 * </ul>
	 */
	void mentioned(CardCommentMentioned e) {
		if (!enabled(e.teamId()).isMentionEnabled()) {
			return;
		}
		Optional<String> url = digests.webhookUrl(e.teamId());
		Map<UUID, MemberInfo> members = members(e.teamId());
		String link = link("?tab=board&card=" + e.cardNumber());
		List<MemberInfo> called = e.mentionedMemberIds().stream().map(members::get).filter(m -> m != null).toList();
		if (e.everyone()) {
			if (url.isPresent() && !called.isEmpty()) {
				send(e.teamId(), url.get(),
						AlertMessages.mentionAll(called.stream().map(AlertService::person).toList(), e.authorName(),
								e.cardNumber(), e.cardTitle(), e.excerpt(), link),
						called.stream().map(MemberInfo::discordUserId).toArray(String[]::new));
			}
			return;
		}
		for (MemberInfo m : called) {
			String discordId = m.discordUserId();
			if (bot.enabled() && discordId != null && !discordId.isBlank()) {
				// DM은 받는 사람만 보니 이름 앞에 <@아이디>를 붙이지 않는다.
				String dm = AlertMessages.mention(new Person(m.name(), null), e.authorName(), e.cardNumber(),
						e.cardTitle(), e.excerpt(), link);
				if (deliver(e.teamId(), "DM", () -> bot.dm(discordId, dm))) {
					continue;
				}
			}
			url.ifPresent(u -> send(e.teamId(), u, AlertMessages.mention(person(m), e.authorName(), e.cardNumber(),
					e.cardTitle(), e.excerpt(), link), discordId));
		}
	}

	// ---- 이벤트 받기: 커밋 뒤, 뒤에서 ----

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	void on(SessionFilesSettled e) {
		background(() -> {
			String agent = sessions.findItem(e.teamId(), e.memberId(), e.sessionId())
				.map(SessionViews.Item::agent)
				.orElse("AI");
			overlap(e.teamId(), e.memberId(), e.cardId(), e.changedFiles(), "AI 세션 · " + agent);
		});
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	void on(AgentEventRecorded e) {
		if (e.isHumanWork()) {
			List<String> files = new ArrayList<>(e.changedFiles() == null ? List.of() : e.changedFiles());
			String label;
			if (IDE_EDITING_SESSION.equals(e.sessionId())) {
				label = "직접 작업 · IntelliJ";
			}
			else if (e.commit() != null) {
				label = "직접 작업 · 커밋";
				if (e.commit().files() != null) {
					files.addAll(e.commit().files());
				}
			}
			else {
				label = "직접 작업 · git";
			}
			background(() -> overlap(e.teamId(), e.memberId(), null, files, label));
		}
		else if (AgentEventRecorded.SESSION_END.equals(e.eventType())
				|| AgentEventRecorded.ARCH_CHECK.equals(e.eventType())) {
			background(() -> checkFailed(e.teamId(), e.memberId(), e.sessionId()));
		}
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	void on(RuleChangePending e) {
		background(() -> rulePending(e));
	}

	private void background(Runnable work) {
		try {
			executor.execute(() -> {
				try {
					work.run();
				}
				catch (RuntimeException ex) {
					log.warn("실시간 알림 계산 실패: {}", ex.toString());
				}
			});
		}
		catch (RejectedExecutionException ex) {
			log.warn("실시간 알림 대기열이 가득 차 건너뜀");
		}
	}

	// ---- 알림 종류 ----

	void overlap(UUID teamId, UUID sourceMemberId, UUID ownCardId, List<String> files, String sourceLabel) {
		Optional<String> url = digests.webhookUrl(teamId);
		if (url.isEmpty() || !enabled(teamId).isOverlapEnabled() || files.isEmpty()) {
			return;
		}
		List<OverlapTargets.Target> found = overlaps.find(teamId, sourceMemberId, ownCardId, files);
		if (found.isEmpty()) {
			return;
		}
		Map<UUID, MemberInfo> members = members(teamId);
		MemberInfo source = members.get(sourceMemberId);
		String sourceName = source == null ? "(알 수 없음)" : source.name();
		Instant now = clock.instant();
		for (OverlapTargets.Target t : found) {
			MemberInfo target = members.get(t.memberId());
			if (target == null) {
				continue;
			}
			String pair = "o:" + sourceMemberId + ":" + t.memberId() + ":";
			List<String> fresh;
			if (t.scopeOnly()) {
				fresh = claim(teamId, pair + "card:" + t.cardId(), now, OVERLAP_REPEAT) ? t.files() : List.of();
			}
			else {
				fresh = t.files().stream().filter(f -> claim(teamId, pair + f, now, OVERLAP_REPEAT)).toList();
			}
			if (fresh.isEmpty()) {
				continue;
			}
			OverlapTargets.Target shown = new OverlapTargets.Target(t.memberId(), t.cardId(), t.cardNumber(),
					t.cardTitle(), t.scopeOnly(), t.humanWork(), fresh);
			String link = t.cardId() != null ? link("?tab=board&card=" + t.cardNumber()) : link("?tab=now");
			send(teamId, url.get(), AlertMessages.overlap(person(target), sourceName, sourceLabel, shown, link),
					target.discordUserId());
		}
	}

	void rulePending(RuleChangePending e) {
		Optional<String> url = digests.webhookUrl(e.teamId());
		if (url.isEmpty() || !enabled(e.teamId()).isRulesEnabled()
				|| !claim(e.teamId(), "r:" + e.versionId(), clock.instant(), ONCE)) {
			return;
		}
		List<MemberInfo> others = teams.activeMembers(e.teamId())
			.stream()
			.filter(m -> !m.id().equals(e.memberId()))
			.toList();
		send(e.teamId(), url.get(), AlertMessages.rulePending(e.memberName(), e.path(), e.versionNo(),
				others.stream().map(AlertService::person).toList(), link("?tab=rules")),
				others.stream().map(MemberInfo::discordUserId).toArray(String[]::new));
	}

	void checkFailed(UUID teamId, UUID memberId, String sessionId) {
		Optional<String> url = digests.webhookUrl(teamId);
		if (url.isEmpty() || !enabled(teamId).isCheckEnabled()) {
			return;
		}
		Optional<SessionViews.Item> found = sessions.findItem(teamId, memberId, sessionId);
		if (found.isEmpty() || !found.get().closed() || found.get().archCheck() == null
				|| !"failed".equals(found.get().archCheck().result())) {
			return;
		}
		SessionViews.Item s = found.get();
		if (!claim(teamId, "c:" + s.id(), clock.instant(), ONCE)) {
			return;
		}
		MemberInfo member = members(teamId).get(memberId);
		if (member == null) {
			return;
		}
		String checkName = "n-plus-one".equals(s.archCheck().kind()) ? "N+1 검사" : "아키텍처 검사";
		OverlapTargets.CardRef card = overlaps.card(teamId, s.cardId()).orElse(null);
		String link = card != null ? link("?tab=board&card=" + card.number()) : link("?tab=now");
		send(teamId, url.get(), AlertMessages.checkFailed(person(member), checkName, card, link),
				member.discordUserId());
	}

	// ---- 도움 ----

	private AlertSetting enabled(UUID teamId) {
		return settings.findById(teamId).orElse(new AlertSetting(teamId, clock.instant()));
	}

	private Map<UUID, MemberInfo> members(UUID teamId) {
		// 나간 팀원은 알림 대상이 아니다(team/01).
		return teams.activeMembers(teamId).stream().collect(Collectors.toMap(MemberInfo::id, Function.identity()));
	}

	private static Person person(MemberInfo m) {
		return new Person(m.name(), m.discordUserId());
	}

	private String link(String query) {
		return webUrl == null ? null : webUrl + "/" + query;
	}

	private boolean claim(UUID teamId, String key, Instant now, Duration repeat) {
		String compact = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
		Integer n = tx.execute(st -> settings.claim(teamId, compact, now, now.minus(repeat)));
		return n != null && n > 0;
	}

	/** 지금 스레드(알림 스레드)에서 보내고, 실패하면 정해진 간격으로 다시 시도한 뒤 포기한다. 주소는 로그에 남기지 않는다. */
	private void send(UUID teamId, String url, String content, String... mentionIds) {
		List<String> mentions = Arrays.stream(mentionIds).filter(id -> id != null && !id.isEmpty()).toList();
		deliver(teamId, "채널", () -> webhook.send(url, content, mentions));
	}

	/** 보내기 한 번을 다시 시도까지 해 본다. 끝내 실패하면 false(받는 쪽 주소·아이디는 로그에 남기지 않는다). */
	private boolean deliver(UUID teamId, String via, Runnable action) {
		for (int attempt = 0;; attempt++) {
			try {
				action.run();
				return true;
			}
			catch (RuntimeException ex) {
				if (attempt >= retryDelaysMs.size()) {
					log.warn("실시간 알림({}) 보내기 포기 team={} 시도={}: {}", via, teamId, attempt + 1,
							ex.getClass().getSimpleName());
					return false;
				}
				log.info("실시간 알림({}) 보내기 실패, 다시 시도 team={} 시도={}: {}", via, teamId, attempt + 1,
						ex.getClass().getSimpleName());
				try {
					Thread.sleep(retryDelaysMs.get(attempt));
				}
				catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					return false;
				}
			}
		}
	}

}
