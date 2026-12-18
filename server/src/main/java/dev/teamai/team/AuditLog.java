package dev.teamai.team;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import dev.teamai.common.KeyFailuresBlocked;
import dev.teamai.common.SecretMasker;
import dev.teamai.team.internal.AuditEntry;
import dev.teamai.team.internal.AuditEntryRepository;
import dev.teamai.team.internal.WebSessionRepository;

/**
 * 감사 기록(ops/01). 누가(팀 키·팀원·시스템), 언제, 무엇을, 대상, IP 앞부분을 남긴다. 키 값은 절대 남기지 않는다(대상·설명도 한 번 더
 * 가린다). 팀 키로만 읽고, 90일 지나면 지운다. 다른 모듈(규칙 승인, 관측, 이벤트 수신, 팀 데이터)도 이 서비스로 남긴다.
 */
@Service
@Transactional(readOnly = true)
public class AuditLog {

	/** 감사 기록 보관 기간. */
	public static final Duration RETENTION = Duration.ofDays(90);

	/** 틀린 키 잠금을 남길 팀: 그 IP 앞부분에서 이 기간 안에 웹 로그인한 팀. */
	static final Duration LOCK_LOOKBACK = Duration.ofDays(14);

	/** 남기는 일. 이름은 API·웹 거르기에 그대로 쓴다. */
	public enum Action {

		/** 개인 키 첫 발급 */
		KEY_ISSUED,
		/** 개인 키 재발급(옛 키 폐기) */
		KEY_REISSUED,
		/** 개인 키 폐기(팀원 내보내기) */
		KEY_REVOKED,
		/** 발급 화면에서 키 파일 받음(파일은 브라우저에서 만든다) */
		KEY_FILE_DOWNLOADED,
		/** 팀 키 재발급 */
		TEAM_KEY_REISSUED,
		MEMBER_ADDED, MEMBER_REMOVED,
		/** 팀원의 에이전트 바꿈(none = AI 안 씀) */
		MEMBER_AGENT_CHANGED,
		INTEGRATION_KEY_ISSUED, INTEGRATION_KEY_REVOKED,
		/** 수집 전용 키(팀 관측) */
		INGEST_KEY_ISSUED, INGEST_KEY_REVOKED,
		/** 팀별 관측 켜기·끄기·바꾸기 */
		OBSERVABILITY_CHANGED,
		RULE_APPROVED,
		/** 숨은 지시 의심을 확인 완료로 표시 */
		RULE_FINDINGS_CHECKED,
		/** 팀원이 원문 공유를 켜거나 끔(훅이 알려 줌) */
		SHARE_PROMPTS_CHANGED,
		/** 같은 곳에서 틀린 키가 여러 번 와서 잠시 막음 */
		LOGIN_LOCKED,
		TEAM_EXPORTED, TEAM_DELETION_SCHEDULED, TEAM_RESTORED, PROMPT_RETENTION_CHANGED,
		/** 팀원·키·설정은 남기고 기록만 비움 */
		TEAM_RECORDS_RESET,
		/** 작업 카드 지움(댓글·활동·리뷰도 같이, 세션은 남기고 연결만 풂) */
		CARD_DELETED,
		/** 팀원이 자기 세션 요약을 고침(고치기 전·후는 요약 편집 이력에) */
		SUMMARY_EDITED

	}

	/** 감사 기록 한 줄(키 값 없음). {@code actorKind}는 TEAM·MEMBER·SYSTEM. */
	public record Entry(UUID id, Instant at, String actorKind, String actorName, String action, String target,
			String detail, String ipPrefix) {
	}

	private final AuditEntryRepository entries;

	private final WebSessionRepository webSessions;

	private final Clock clock;

	AuditLog(AuditEntryRepository entries, WebSessionRepository webSessions, Optional<Clock> clock) {
		this.entries = entries;
		this.webSessions = webSessions;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	/** 지금 요청을 보낸 키(팀 키·개인 키)의 일로 남긴다. IP 앞부분은 지금 요청에서 읽는다. */
	@Transactional
	public void record(Caller actor, Action action, String target, String detail) {
		String kind = actor.isMember() ? "MEMBER" : actor.kind() == Caller.Kind.TEAM ? "TEAM" : "SYSTEM";
		String name = actor.isMember() ? actor.memberName() : actor.kind() == Caller.Kind.TEAM ? "팀 키" : "연동 키";
		save(actor.teamId(), kind, actor.memberId(), name, action, target, detail, ipPrefix(currentIp()));
	}

	/** 사람이 아닌 서버가 한 일(스케줄 작업, 잠금)로 남긴다. */
	@Transactional
	public void recordSystem(UUID teamId, Action action, String target, String detail, String ipPrefix) {
		save(teamId, "SYSTEM", null, "서버", action, target, detail, ipPrefix);
	}

	/** 최근 순(팀 키 전용). {@code action}이 있으면 그 종류만. */
	public List<Entry> list(Caller caller, UUID teamId, Action action, int limit) {
		caller.requireTeamKey(teamId);
		Limit l = Limit.of(Math.clamp(limit, 1, 500));
		List<AuditEntry> rows = action == null ? entries.findByTeamIdOrderByAtDescSeqDesc(teamId, l)
				: entries.findByTeamIdAndActionOrderByAtDescSeqDesc(teamId, action.name(), l);
		return rows.stream()
			.map(e -> new Entry(e.getId(), e.getAt(), e.getActorKind(), e.getActorName(), e.getAction(), e.getTarget(),
					e.getDetail(), e.getIpPrefix()))
			.toList();
	}

	/** 90일 지난 감사 기록을 지운다(한 시간마다, 테스트에서도 부른다). */
	@Scheduled(fixedDelayString = "${teamai.audit.cleanup-delay-ms:3600000}")
	@Transactional
	public int deleteExpired() {
		return entries.deleteOlderThan(clock.instant().minus(RETENTION));
	}

	/** 틀린 키 잠금: IP 단위라 팀을 모르므로 그 IP 앞부분에서 최근 14일 안에 웹 로그인한 팀에 남긴다. */
	@EventListener
	@Transactional
	public void on(KeyFailuresBlocked event) {
		String prefix = ipPrefix(event.ip());
		if (prefix == null) {
			return;
		}
		long minutes = Math.max(1, Duration.between(clock.instant(), event.until()).toMinutes());
		for (UUID teamId : webSessions.teamsLoggedInFrom(prefix, clock.instant().minus(LOCK_LOOKBACK))) {
			recordSystem(teamId, Action.LOGIN_LOCKED, null, "틀린 키가 여러 번 와서 " + minutes + "분 동안 막음", prefix);
		}
	}

	private void save(UUID teamId, String kind, UUID memberId, String name, Action action, String target, String detail,
			String ipPrefix) {
		entries.save(new AuditEntry(teamId, clock.instant(), kind, memberId, clip(name, 100), action.name(),
				clip(target, 200), clip(detail, 300), ipPrefix));
	}

	private static String clip(String value, int max) {
		return value == null || value.isBlank() ? null : SecretMasker.maskAndTruncate(value.strip(), max);
	}

	/** 지금 요청의 접속 IP(Caddy 뒤에서는 실제 IP). 요청 밖이면 {@code null}. */
	static String currentIp() {
		if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
			HttpServletRequest request = attrs.getRequest();
			return request.getRemoteAddr();
		}
		return null;
	}

	/** IP 앞부분만: IPv4는 앞 세 칸({@code 203.0.113.x}), IPv6는 앞 세 묶음({@code 2001:db8:1::/48}). */
	public static String ipPrefix(String ip) {
		if (ip == null || ip.isBlank()) {
			return null;
		}
		String v = ip.strip();
		if (v.startsWith("::ffff:") && v.indexOf('.') > 0) {
			v = v.substring(7);
		}
		if (v.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
			return v.substring(0, v.lastIndexOf('.')) + ".x";
		}
		if (v.contains(":")) {
			String[] parts = v.split(":", -1);
			StringBuilder sb = new StringBuilder();
			int n = 0;
			for (String p : parts) {
				if (p.isEmpty() || n == 3) {
					break;
				}
				sb.append(n == 0 ? "" : ":").append(p.toLowerCase(java.util.Locale.ROOT));
				n++;
			}
			return n == 0 ? null : sb + "::/48";
		}
		return null;
	}

}
