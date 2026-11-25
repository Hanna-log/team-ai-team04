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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

	RulesService(RuleVersionRepository versions, RuleVersionInserter inserter, Optional<Clock> clock) {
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
			inserter.insertIfNew(UUID.randomUUID(), event.teamId(), f.path(), hash, f.content(), f.truncated(),
					event.memberId(), event.memberName(), event.occurredAt(), clock.instant());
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
					v.getMemberName(), v.getOccurredAt(), v.isTruncated(), v.getContent(), diff));
			prev = v.getContent();
		}
		return out.reversed();
	}

	/** 승인 대기 변경(최근 먼저). 매일 요약의 '주의' 칸에도 쓴다. */
	public List<RuleViews.PendingChange> pending(UUID teamId) {
		return versions.findByTeamIdAndStatusOrderByOccurredAtDesc(teamId, RuleVersion.PENDING)
			.stream()
			.map(v -> new RuleViews.PendingChange(v.getId(), v.getPath(), v.getVersionNo(), v.getMemberName(),
					v.getOccurredAt()))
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
