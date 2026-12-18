package dev.teamai.digest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import dev.teamai.board.BoardService;
import dev.teamai.common.ApiException;
import dev.teamai.digest.internal.DigestSetting;
import dev.teamai.digest.internal.DigestSettingRepository;
import dev.teamai.rules.RulesService;
import dev.teamai.session.SessionService;
import dev.teamai.team.Caller;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamService;

/** 매일 진행 요약 설정(팀 키 전용)과 보내기. */
@Service
public class DigestService {

	public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	public static final Duration WINDOW = Duration.ofHours(24);

	private static final Logger log = LoggerFactory.getLogger(DigestService.class);

	private final DigestSettingRepository settings;

	private final TeamService teams;

	private final SessionService sessions;

	private final BoardService board;

	private final RulesService rules;

	private final DiscordWebhook webhook;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final dev.teamai.board.ReviewService reviews;

	private final List<String> allowedPrefixes;

	DigestService(DigestSettingRepository settings, TeamService teams, SessionService sessions, BoardService board,
			RulesService rules, DiscordWebhook webhook, TransactionTemplate tx, Optional<Clock> clock,
			dev.teamai.board.ReviewService reviews,
			@Value("${teamai.digest.webhook-prefixes:https://discord.com/api/webhooks/,https://discordapp.com/api/webhooks/}") String prefixes) {
		this.settings = settings;
		this.reviews = reviews;
		this.teams = teams;
		this.sessions = sessions;
		this.board = board;
		this.rules = rules;
		this.webhook = webhook;
		this.tx = tx;
		this.clock = clock.orElse(Clock.systemUTC());
		this.allowedPrefixes = Arrays.stream(prefixes.split(",")).map(String::strip).filter(p -> !p.isEmpty()).toList();
	}

	public DigestSettingView setting(Caller caller, UUID teamId) {
		caller.requireTeamKey(teamId);
		return settings.findById(teamId).map(DigestService::view).orElse(new DigestSettingView(false, null, 9, false, ZONE.getId()));
	}

	/** 웹훅 주소가 {@code null}이거나 비어 있으면 저장된 주소를 그대로 둔다. */
	public DigestSettingView save(Caller caller, UUID teamId, String webhookUrl, Integer sendHour, boolean enabled) {
		caller.requireTeamKey(teamId);
		int hour = sendHour == null ? 9 : sendHour;
		if (hour < 0 || hour > 23) {
			throw ApiException.badRequest("보내는 시각은 0~23시 사이여야 합니다.");
		}
		String url = webhookUrl == null || webhookUrl.isBlank() ? null : webhookUrl.strip();
		if (url != null && (url.length() > 500 || allowedPrefixes.stream().noneMatch(url::startsWith))) {
			throw ApiException.badRequest("디스코드 웹훅 주소(https://discord.com/api/webhooks/...)를 넣어 주세요.");
		}
		return tx.execute(status -> {
			Optional<DigestSetting> found = settings.findById(teamId);
			if (found.isEmpty() && url == null) {
				throw ApiException.badRequest("웹훅 주소가 필요합니다.");
			}
			DigestSetting s = found.orElseGet(() -> new DigestSetting(teamId, url, hour, enabled, clock.instant()));
			s.update(url, hour, enabled, clock.instant());
			return view(settings.save(s));
		});
	}

	/** "지금 보내 보기": 하루 한 번 기록과 상관없이 지금 보낸다. 기록이 없으면 그렇다는 한 줄을 보낸다. */
	public int sendNow(Caller caller, UUID teamId) {
		caller.requireTeamKey(teamId);
		DigestSetting s = settings.findById(teamId)
			.orElseThrow(() -> ApiException.badRequest("먼저 웹훅 주소를 저장해 주세요."));
		Instant now = clock.instant();
		List<String> parts = compose(teamId, now);
		if (parts.isEmpty()) {
			parts = List.of("**📋 " + teams.team(teamId).name() + " 매일 진행 요약 · " + today(now)
					+ "**\n지난 24시간 기록이 없어요. (시험 메시지)");
		}
		try {
			parts.forEach(p -> webhook.send(s.getWebhookUrl(), p));
		}
		catch (RuntimeException e) {
			log.warn("매일 진행 요약 시험 보내기 실패 team={}: {}", teamId, e.getClass().getSimpleName());
			throw new ApiException(HttpStatus.BAD_GATEWAY, "디스코드로 보내지 못했습니다. 웹훅 주소를 확인해 주세요.");
		}
		return parts.size();
	}

	/** 스케줄러가 부른다. 보내는 시각이 지난 팀마다 오늘 한 번만 보낸다. 보낸 팀 수를 돌려준다. */
	public int runDue(Instant now) {
		ZonedDateTime local = now.atZone(ZONE);
		int sent = 0;
		for (DigestSetting s : settings.findByEnabledTrue()) {
			if (local.getHour() < s.getSendHour()) {
				continue;
			}
			LocalDate date = local.toLocalDate();
			Integer claimed = tx.execute(st -> settings.claimDay(s.getTeamId(), date, now));
			if (claimed == null || claimed == 0) {
				continue;
			}
			String result;
			try {
				List<String> parts = compose(s.getTeamId(), now);
				parts.forEach(p -> webhook.send(s.getWebhookUrl(), p));
				result = parts.isEmpty() ? "empty" : "sent";
				if (!parts.isEmpty()) {
					sent++;
				}
			}
			catch (RuntimeException e) {
				// 다시 보내지 않고 다음 날 새로 보낸다. 웹훅 주소는 로그에 남기지 않는다.
				log.warn("매일 진행 요약 보내기 실패 team={} date={}: {}", s.getTeamId(), date, e.getClass().getSimpleName());
				result = "failed";
			}
			String r = result;
			tx.executeWithoutResult(st -> settings.markDay(s.getTeamId(), date, r));
		}
		return sent;
	}

	/** 실시간 알림용: 팀이 저장한 웹훅 주소(매일 요약 켜짐과 상관없이). 호출자 검증은 부르는 쪽이 맡는다. */
	public Optional<String> webhookUrl(UUID teamId) {
		return settings.findById(teamId).map(DigestSetting::getWebhookUrl);
	}

	List<String> compose(UUID teamId, Instant now) {
		Instant since = now.minus(WINDOW);
		return DigestComposer.compose(teams.team(teamId).name(), today(now), sessions.activeSince(teamId, since),
				board.statusChangesSince(teamId, since), board.overlapsSince(teamId, since),
				// 승인이 끝났거나 기준인 버전은 숨은 지시 의심이 남아 있어도 뺀다. 할 일이 없는데 매일 같은 줄이 나오기 때문이다(웹 화면에는 남는다).
				rules.pending(teamId).stream().filter(r -> "PENDING".equals(r.status())).toList(),
				reviews.reviewCountSince(teamId, since), teams.members(teamId)
					.stream()
					.filter(MemberInfo::removed)
					.map(MemberInfo::id)
					.collect(java.util.stream.Collectors.toSet()));
	}

	private static LocalDate today(Instant now) {
		return now.atZone(ZONE).toLocalDate();
	}

	private static DigestSettingView view(DigestSetting s) {
		String url = s.getWebhookUrl();
		String hint = "…" + url.substring(Math.max(0, url.length() - 4));
		return new DigestSettingView(true, hint, s.getSendHour(), s.isEnabled(), ZONE.getId());
	}

}
