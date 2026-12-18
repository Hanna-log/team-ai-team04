package dev.teamai.rules;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.common.ApiException;
import dev.teamai.ingest.RuleFilesReported;
import dev.teamai.rules.internal.RuleVersion;
import dev.teamai.rules.internal.RuleVersionInserter;
import dev.teamai.rules.internal.RuleVersionRepository;
import dev.teamai.team.Caller;

/** 공용 규칙 파일 이력: 받은 내용을 버전으로 남기고, 승인 대기 변경과 파일별 이력을 같은 팀에만 보여 준다. */
@Service
@Transactional(readOnly = true)
public class RulesService {

	private final RuleVersionRepository versions;

	private final RuleVersionInserter inserter;

	private final Clock clock;

	private final org.springframework.context.ApplicationEventPublisher publisher;

	private final dev.teamai.team.AuditLog audit;

	RulesService(RuleVersionRepository versions, RuleVersionInserter inserter, Optional<Clock> clock,
			org.springframework.context.ApplicationEventPublisher publisher, dev.teamai.team.AuditLog audit) {
		this.audit = audit;
		this.publisher = publisher;
		this.versions = versions;
		this.inserter = inserter;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	/** 처음 보는 내용(팀·파일·해시)만 새 버전으로 남긴다. 팀의 첫 버전은 기준, 그 뒤는 승인 대기. */
	@EventListener
	@Transactional
	public void on(RuleFilesReported event) {
		for (RuleFilesReported.File f : event.files()) {
			String hash = sha256(f.content());
			if (versions.existsByTeamIdAndPathAndContentHash(event.teamId(), f.path(), hash)) {
				continue;
			}
			UUID id = UUID.randomUUID();
			int inserted = inserter.insertIfNew(id, event.teamId(), f.path(), hash, f.content(), f.truncated(),
					event.memberId(), event.memberName(), event.occurredAt(), clock.instant(),
					HiddenInstructionScanner.encode(HiddenInstructionScanner.scan(f.content())));
			if (inserted == 1) {
				versions.findById(id)
					.filter(v -> RuleVersion.PENDING.equals(v.getStatus()))
					.ifPresent(v -> publisher.publishEvent(new RuleChangePending(v.getTeamId(), v.getId(), v.getPath(),
							v.getVersionNo(), v.getMemberId(), v.getMemberName())));
			}
		}
	}

	public RuleViews.Overview overview(Caller caller, UUID teamId) {
		caller.requireTeam(teamId);
		List<RuleVersion> all = versions.findByTeamIdOrderByPathAscVersionNoAsc(teamId);
		Map<String, List<RuleVersion>> byPath = new LinkedHashMap<>();
		all.forEach(v -> byPath.computeIfAbsent(v.getPath(), k -> new ArrayList<>()).add(v));
		List<RuleViews.FileSummary> files = byPath.values().stream().map(list -> {
			RuleVersion last = list.getLast();
			int pending = (int) list.stream().filter(v -> RuleVersion.PENDING.equals(v.getStatus())).count();
			return new RuleViews.FileSummary(last.getPath(), last.getVersionNo(), pending, last.getOccurredAt(),
					last.getMemberName());
		}).toList();
		return new RuleViews.Overview(pending(teamId), files);
	}

	/** 파일 하나의 버전들(최신 먼저)과 앞 버전과의 차이. */
	public List<RuleViews.Version> history(Caller caller, UUID teamId, String path) {
		caller.requireTeam(teamId);
		List<RuleVersion> list = versions.findByTeamIdAndPathOrderByVersionNoAsc(teamId, path);
		List<RuleViews.Version> out = new ArrayList<>();
		String prev = null;
		for (RuleVersion v : list) {
			List<RuleViews.DiffLine> diff = prev == null ? List.of() : LineDiff.diff(prev, v.getContent());
			out.add(new RuleViews.Version(v.getId(), v.getPath(), v.getVersionNo(), v.getStatus(), v.getContentHash(),
					v.getMemberId(), v.getMemberName(), v.getOccurredAt(), v.isTruncated(), v.getContent(), diff,
					v.getApprovedByName(), v.getApprovedAt(), HiddenInstructionScanner.decode(v.getFindings())));
			prev = v.getContent();
		}
		return out.reversed();
	}

	/**
	 * 승인 대기 버전을 같은 팀의 다른 팀원이 승인한다. 승인된 버전은 그 파일의 새 기준이 되고, 그보다 오래된 승인 대기 버전은
	 * 대체됨으로 정리한다. 팀 키와 변경한 팀원 본인의 승인은 거부한다.
	 */
	@Transactional
	public RuleViews.Approval approve(Caller caller, UUID teamId, UUID versionId) {
		caller.requireTeam(teamId);
		if (!caller.isMember()) {
			throw ApiException.forbidden("승인은 팀원 한 명의 확인이 필요해 개인 키로만 할 수 있습니다.");
		}
		RuleVersion v = versions.findById(versionId)
			.filter(x -> x.getTeamId().equals(teamId))
			.orElseThrow(() -> ApiException.notFound("규칙 버전을 찾을 수 없습니다."));
		if (!RuleVersion.PENDING.equals(v.getStatus())) {
			throw new ApiException(HttpStatus.CONFLICT, "승인 대기 버전이 아닙니다.");
		}
		if (caller.isMember(v.getMemberId())) {
			throw ApiException.forbidden("변경한 팀원 본인은 승인할 수 없습니다.");
		}
		v.approve(caller.memberId(), caller.memberName(), clock.instant());
		int superseded = 0;
		for (RuleVersion older : versions.findByTeamIdAndPathOrderByVersionNoAsc(teamId, v.getPath())) {
			if (older.getVersionNo() < v.getVersionNo() && RuleVersion.PENDING.equals(older.getStatus())) {
				older.supersede();
				superseded++;
			}
		}
		audit.record(caller, dev.teamai.team.AuditLog.Action.RULE_APPROVED, v.getPath(),
				"v" + v.getVersionNo() + " 승인" + (v.getMemberName() == null ? "" : "(바꾼 사람 " + v.getMemberName() + ")"));
		return new RuleViews.Approval(v.getId(), v.getStatus(), v.getApprovedByName(), v.getApprovedAt(), superseded);
	}

	/**
	 * 숨은 지시 의심을 '확인 완료'로 표시한다. 팀원 한 명이 누르면 팀 전체의 경고 띠에서 빠지고, 그 파일의 새 버전에 의심이 있으면 다시
	 * 나온다. 승인 대기 버전은 승인으로만 처리한다.
	 */
	@Transactional
	public void checkFindings(Caller caller, UUID teamId, UUID versionId) {
		caller.requireTeam(teamId);
		if (!caller.isMember()) {
			throw ApiException.forbidden("확인 완료는 개인 키로만 할 수 있습니다.");
		}
		RuleVersion v = versions.findById(versionId)
			.filter(x -> x.getTeamId().equals(teamId))
			.orElseThrow(() -> ApiException.notFound("규칙 버전을 찾을 수 없습니다."));
		if (RuleVersion.PENDING.equals(v.getStatus())) {
			throw new ApiException(HttpStatus.CONFLICT, "승인 대기 버전은 공용 규칙 화면에서 승인해 주세요.");
		}
		if (v.getFindings() == null || v.getCheckedAt() != null) {
			return;
		}
		v.checkFindings(caller.memberId(), caller.memberName(), clock.instant());
		audit.record(caller, dev.teamai.team.AuditLog.Action.RULE_FINDINGS_CHECKED, v.getPath(),
				"v" + v.getVersionNo() + " 숨은 지시 의심 확인 완료");
	}

	/**
	 * 주의할 변경(최근 먼저): 승인 대기 버전과, 아직 확인 완료하지 않은 숨은 지시 의심이 있는 파일의 최신 버전. 매일 요약의 '주의' 칸과 훅의 "승인 안 된
	 * 변경" 한 줄에도 쓴다.
	 */
	public List<RuleViews.PendingChange> pending(UUID teamId) {
		Map<String, RuleVersion> latest = new LinkedHashMap<>();
		versions.findByTeamIdOrderByPathAscVersionNoAsc(teamId).forEach(v -> latest.put(v.getPath(), v));
		List<RuleVersion> out = new ArrayList<>(
				versions.findByTeamIdAndStatusOrderByOccurredAtDesc(teamId, RuleVersion.PENDING));
		latest.values()
			.stream()
			.filter(v -> v.getFindings() != null && v.getCheckedAt() == null && !RuleVersion.PENDING.equals(v.getStatus()))
			.forEach(out::add);
		out.sort((a, b) -> b.getOccurredAt().compareTo(a.getOccurredAt()));
		return out.stream()
			.map(v -> new RuleViews.PendingChange(v.getId(), v.getPath(), v.getVersionNo(), v.getStatus(),
					v.getMemberName(), v.getOccurredAt(), HiddenInstructionScanner.decode(v.getFindings())))
			.toList();
	}

	static String sha256(String content) {
		try {
			byte[] d = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(d);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
