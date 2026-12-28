package dev.teamai.board;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.board.internal.BranchCardFinder;
import dev.teamai.board.internal.CardActivity;
import dev.teamai.board.internal.CardActivityRepository;
import dev.teamai.board.internal.CardDeletion;
import dev.teamai.board.internal.CardOverlap;
import dev.teamai.board.internal.CardOverlapRepository;
import dev.teamai.board.internal.WorkCard;
import dev.teamai.board.internal.WorkCardRepository;
import dev.teamai.common.ApiException;
import dev.teamai.session.ArchCheckResult;
import dev.teamai.session.SessionService;
import dev.teamai.session.SessionViews;
import dev.teamai.team.AuditLog;
import dev.teamai.team.Caller;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamService;

/**
 * board 모듈의 공개 API. 같은 팀의 팀 키와 개인 키 모두 카드를 보고, 만들고, 옮길 수 있다.
 */
@Service
@Transactional(readOnly = true)
public class BoardService {

	static final int MAX_SCOPE_PATTERNS = 50;

	static final int MAX_PATTERN_LENGTH = 300;

	static final int MAX_DESCRIPTION_LENGTH = 4_000;

	static final int HANDOFF_SESSIONS = 5;

	static final int HANDOFF_FILES = 30;

	static final int HANDOFF_RECORDS = 10;

	private final WorkCardRepository cards;

	private final CardOverlapRepository overlaps;

	private final CardActivityRepository activities;

	private final TeamService teams;

	private final SessionService sessions;

	private final Clock clock;

	private final BranchCardFinder branchCards;

	private final CardDeletion deletion;

	private final AuditLog audit;

	BoardService(WorkCardRepository cards, CardOverlapRepository overlaps, CardActivityRepository activities,
			TeamService teams, SessionService sessions, Optional<Clock> clock, BranchCardFinder branchCards,
			CardDeletion deletion, AuditLog audit) {
		this.branchCards = branchCards;
		this.deletion = deletion;
		this.audit = audit;
		this.cards = cards;
		this.overlaps = overlaps;
		this.activities = activities;
		this.teams = teams;
		this.sessions = sessions;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	public record NewCard(String title, String description, UUID assigneeId, LocalDate dueDate,
			List<String> fileScope) {

		public NewCard(String title, UUID assigneeId, LocalDate dueDate, List<String> fileScope) {
			this(title, null, assigneeId, dueDate, fileScope);
		}

	}

	public List<CardView> list(Caller caller, UUID teamId) {
		caller.requireTeam(teamId);
		return toViews(caller, teamId,
				cards.findByTeamIdOrderByCreatedAtAsc(teamId).stream().filter(c -> !c.isHidden()).toList());
	}

	public CardView get(Caller caller, UUID cardId) {
		WorkCard card = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("카드를 찾을 수 없습니다."));
		caller.requireTeam(card.getTeamId());
		return toViews(caller, card.getTeamId(), List.of(card)).getFirst();
	}

	/** 내 세션이 다른 팀원의 진행 중 카드와 겹친 기록. 세션 주인의 개인 키로만 읽는다(세션 종료 훅이 경고에 쓴다). */
	public List<CardView.Overlap> overlapsForSession(Caller caller, String sessionId) {
		Optional<UUID> sessionPk = sessions.findOwnSession(caller, sessionId);
		if (sessionPk.isEmpty()) {
			return List.of();
		}
		List<CardOverlap> rows = overlaps.findBySourceSessionPk(sessionPk.get());
		if (rows.isEmpty()) {
			return List.of();
		}
		UUID teamId = rows.getFirst().getTeamId();
		Map<UUID, MemberInfo> members = memberMap(teamId);
		Map<UUID, String> titles = titles(
				rows.stream().map(CardOverlap::getTargetCardId).filter(Objects::nonNull).toList());
		return rows.stream()
			.map(o -> new CardView.Overlap(o.getDetectedAt(), o.getTargetMemberId(),
					memberName(members, o.getTargetMemberId()), o.getTargetCardId(),
					o.getTargetCardId() == null ? null : titles.get(o.getTargetCardId()), splitLines(o.getFiles()),
					o.isTargetHumanWork()))
			.toList();
	}

	/**
	 * 작업 전 겹침 검사용 목록. 개인 키 주인과 같은 팀에서 다른 팀원이 담당한 진행 중 카드만 담는다(훅이 받아 두고 로컬에서 비교한다).
	 */
	public List<CardView.WatchCard> overlapWatch(Caller caller) {
		caller.requireMemberKey();
		UUID teamId = caller.teamId();
		List<WorkCard> targets = cards.findByTeamIdAndStatus(teamId, CardStatus.IN_PROGRESS)
			.stream()
			.filter(c -> c.getAssigneeId() != null && !c.getAssigneeId().equals(caller.memberId()))
			.toList();
		Map<UUID, java.util.Set<String>> human = new java.util.LinkedHashMap<>(sessions.recentHumanWork(teamId));
		human.remove(caller.memberId());
		if (targets.isEmpty() && human.isEmpty()) {
			return List.of();
		}
		Map<UUID, MemberInfo> members = memberMap(teamId);
		Map<UUID, java.util.Set<String>> touched = sessions.changedFilesByCards(teamId,
				targets.stream().map(WorkCard::getId).toList());
		List<CardView.WatchCard> result = new ArrayList<>();
		Map<UUID, java.util.Set<String>> aiFilesByMember = new HashMap<>();
		for (WorkCard c : targets) {
			List<String> files = touched.getOrDefault(c.getId(), java.util.Set.of())
				.stream()
				.filter(f -> !PathPatterns.isIgnoredForOverlap(f))
				.toList();
			List<String> scope = splitLines(c.getFileScope())
				.stream()
				.filter(p -> !PathPatterns.isIgnoredForOverlap(p))
				.toList();
			aiFilesByMember.computeIfAbsent(c.getAssigneeId(), k -> new java.util.HashSet<>()).addAll(files);
			result.add(new CardView.WatchCard(c.getId(), c.shownTitle(), c.getAssigneeId(),
					memberName(members, c.getAssigneeId()), scope, files));
		}
		// 직접 작업: 같은 팀원의 카드 연결 세션이 이미 보낸 파일은 빼서 같은 파일이 두 번 잡히지 않게 한다.
		human.forEach((memberId, files) -> {
			if (!members.containsKey(memberId)) {
				return;
			}
			java.util.Set<String> ai = aiFilesByMember.getOrDefault(memberId, java.util.Set.of());
			List<String> only = files.stream()
				.filter(f -> !ai.contains(f) && !PathPatterns.isIgnoredForOverlap(f))
				.toList();
			if (!only.isEmpty()) {
				result.add(new CardView.WatchCard(null, null, memberId, memberName(members, memberId), List.of(),
						only, true));
			}
		});
		return result;
	}

	/**
	 * 팀의 '지금 작업 중' 목록. 팀 키와 같은 팀 개인 키 모두 읽는다. 쿼리 수는 팀원·세션 수와 상관없이 일정하다.
	 *
	 * @param path 있으면 그 파일을 지금 건드리는 작업을 {@code lookup}에 담는다
	 */
	public WorkingNowView workingNow(Caller caller, UUID teamId, String path) {
		caller.requireTeam(teamId);
		Map<UUID, MemberInfo> members = activeMemberMap(teamId);
		List<dev.teamai.session.ActiveWork> active = sessions.activeWork(teamId);
		List<WorkCard> inProgress = cards.findByTeamIdAndStatus(teamId, CardStatus.IN_PROGRESS);
		Map<UUID, WorkCard> known = new HashMap<>();
		inProgress.forEach(c -> known.put(c.getId(), c));
		List<UUID> missing = active.stream()
			.map(dev.teamai.session.ActiveWork::cardId)
			.filter(id -> id != null && !known.containsKey(id))
			.distinct()
			.toList();
		known.putAll(cardMap(missing));
		Map<UUID, WorkingNowView.CardRef> refs = new HashMap<>();
		known.forEach((id, c) -> refs.put(id, new WorkingNowView.CardRef(id, c.getNumber(), c.shownTitle())));
		List<WorkingNowAssembler.ScopeCard> scopes = inProgress.stream()
			.filter(c -> c.getAssigneeId() != null)
			.map(c -> new WorkingNowAssembler.ScopeCard(refs.get(c.getId()), c.getAssigneeId(),
					splitLines(c.getFileScope()), c.getUpdatedAt()))
			.toList();
		return WorkingNowAssembler.assemble(members, active, refs, scopes, path);
	}

	/**
	 * 홈 화면 '알고 진행': 지금 작업 중에서 {@code path}가 겹친 상대 카드와 내 카드에 '겹침 경고 뒤 계속 고침' 기록을 남긴다. 훅의
	 * 작업 전 겹침 경고 뒤 계속하기와 같은 카드 활동 기록이다. 개인 키만 쓸 수 있고, 내 작업과 겹친 파일이어야 한다.
	 * @return 남긴 카드 활동 기록의 아이디(겹친 양쪽 모두 카드가 없으면 빈 목록). 홈의 '되돌리기'가 그대로 돌려준다.
	 */
	@Transactional
	public List<UUID> continueOverlap(Caller caller, UUID teamId, String path) {
		caller.requireTeam(teamId);
		caller.requireMemberKey();
		String target = PathPatterns.normalize(path);
		WorkingNowView.FileRow row = workingNow(caller, teamId, null).files()
			.stream()
			.filter(r -> r.overlap() && r.path().equals(target))
			.findFirst()
			.orElseThrow(() -> ApiException.notFound("지금 겹친 파일이 아닙니다."));
		List<WorkingNowView.Worker> mine = row.workers().stream().filter(w -> caller.isMember(w.memberId())).toList();
		if (mine.isEmpty()) {
			throw ApiException.forbidden("내 작업과 겹친 파일이 아닙니다.");
		}
		UUID own = mine.stream().map(w -> w.card() == null ? null : w.card().id()).filter(Objects::nonNull)
			.findFirst().orElse(null);
		Map<UUID, WorkCard> byId = cardMap(row.workers().stream()
			.filter(w -> !caller.isMember(w.memberId()) && w.card() != null)
			.map(w -> w.card().id())
			.distinct()
			.toList());
		Instant now = clock.instant();
		List<UUID> saved = new ArrayList<>();
		java.util.Set<UUID> humanOthers = new java.util.LinkedHashSet<>();
		for (WorkingNowView.Worker w : row.workers()) {
			if (!caller.isMember(w.memberId()) && w.card() == null) {
				humanOthers.add(w.memberId());
			}
		}
		for (WorkCard other : byId.values()) {
			if (other.getId().equals(own)) {
				continue;
			}
			saved.add(activities.save(new CardActivity(teamId, other.getId(), CardActivity.OVERLAP_CONTINUED,
					caller.memberId(), own, caller.memberId(), target, now)).getId());
			if (own != null) {
				saved.add(activities.save(new CardActivity(teamId, own, CardActivity.OVERLAP_CONTINUED, caller.memberId(),
						other.getId(), other.getAssigneeId(), target, now)).getId());
			}
		}
		if (own != null) {
			for (UUID other : humanOthers) {
				saved.add(activities.save(new CardActivity(teamId, own, CardActivity.OVERLAP_CONTINUED, caller.memberId(),
						null, other, target, now)).getId());
			}
		}
		return saved;
	}

	/**
	 * 홈 '알고 진행' 되돌리기(ui/02): {@link #continueOverlap}이 돌려준 기록만, 남긴 본인이 {@code since} 뒤에 남긴 것만 지운다. 다른 팀·다른 팀원·다른
	 * 종류의 기록이 하나라도 섞이면 404, 시간이 지났으면 409이고 아무것도 지우지 않는다.
	 */
	@Transactional
	public void undoContinueOverlap(Caller caller, UUID teamId, java.util.Collection<UUID> activityIds, Instant since) {
		caller.requireTeam(teamId);
		caller.requireMemberKey();
		List<CardActivity> found = activities.findAllById(activityIds);
		boolean allMine = !activityIds.isEmpty() && found.size() == new java.util.HashSet<>(activityIds).size()
				&& found.stream()
					.allMatch(a -> a.getTeamId().equals(teamId) && CardActivity.OVERLAP_CONTINUED.equals(a.getKind())
							&& caller.isMember(a.getMemberId()));
		if (!allMine) {
			throw ApiException.notFound("되돌릴 '알고 진행' 기록을 찾을 수 없습니다.");
		}
		if (found.stream().anyMatch(a -> a.getOccurredAt().isBefore(since))) {
			throw ApiException.conflict("되돌릴 수 있는 시간이 지났어요.");
		}
		activities.deleteAll(found);
	}

	/** 카드마다 이 팀원에게 담당자가 바뀐 가장 최근 때(그런 기록이 없는 카드는 빠진다). 홈 화면의 '나에게 온 인수인계'에 쓴다. */
	public Map<UUID, Instant> lastAssignedTo(UUID teamId, UUID memberId, java.util.Collection<UUID> cardIds) {
		if (cardIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Instant> result = new HashMap<>();
		for (CardActivity a : activities.findByCardIdInOrderByOccurredAtDesc(cardIds)) {
			if (a.getTeamId().equals(teamId) && CardActivity.ASSIGNEE_CHANGED.equals(a.getKind())
					&& memberId.equals(a.getToMemberId())) {
				result.putIfAbsent(a.getCardId(), a.getOccurredAt());
			}
		}
		return result;
	}

	/** 이 팀원이 {@code since} 뒤에 '겹침 경고 뒤 계속 고침'을 남긴 파일(홈 화면이 이미 알고 진행한 겹침을 숨길 때 쓴다). */
	public java.util.Set<String> continuedPaths(UUID teamId, UUID memberId, Instant since) {
		return activities
			.findByTeamIdAndKindAndOccurredAtGreaterThanEqualOrderByOccurredAtAsc(teamId,
					CardActivity.OVERLAP_CONTINUED, since)
			.stream()
			.filter(a -> memberId.equals(a.getMemberId()) && a.getFilePath() != null)
			.map(CardActivity::getFilePath)
			.collect(Collectors.toSet());
	}

	@Transactional
	public CardView create(Caller caller, UUID teamId, NewCard input) {
		caller.requireTeam(teamId);
		String title = input.title() == null ? "" : input.title().strip();
		if (title.isEmpty()) {
			throw ApiException.badRequest("카드 제목을 입력해 주세요.");
		}
		String description = cleanDescription(input.description());
		if (input.assigneeId() != null && activeMemberMap(teamId).get(input.assigneeId()) == null) {
			throw ApiException.badRequest("담당자는 이 팀의 팀원이어야 합니다.");
		}
		WorkCard card = new WorkCard(teamId, cards.nextNumber(teamId), title, description, input.assigneeId(), input.dueDate(),
				String.join("\n", cleanScope(input.fileScope())), clock.instant());
		card.createdBy(caller.isMember() ? caller.memberId() : null);
		card = cards.save(card);
		return toViews(caller, teamId, List.of(card)).getFirst();
	}

	/** 웹에서 GitHub 이슈를 가져와 새 카드를 만든다. 개인 키로 가져왔으면 그 팀원이 만든 사람이다. */
	private WorkCard newImportedCard(Caller caller, UUID teamId) {
		WorkCard card = new WorkCard(teamId, cards.nextNumber(teamId), "GitHub 이슈로 가져온 작업", null, null, null, "",
				clock.instant());
		card.createdBy(caller.isMember() ? caller.memberId() : null);
		return cards.save(card);
	}

	public GitHubIssue requireGitHubCard(Caller caller, UUID cardId) {
		WorkCard card = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("카드를 찾을 수 없습니다."));
		caller.requireTeam(card.getTeamId());
		return card.getGitHubIssue();
	}

	@Transactional
	public CardView connectGitHubIssue(Caller caller, UUID teamId, UUID cardId, GitHubIssue issue) {
		caller.requireTeam(teamId);
		cards.lockGitHubLinks(teamId);
		WorkCard existing = cards.findByTeamIdAndGithubIssueRepositoryIdAndGithubIssueNumber(
				teamId, issue.repositoryId(), issue.number()).orElse(null);
		if (existing != null && existing.isHidden() && cardId != null && !deletion.hasRecords(teamId, existing.getId())) {
			// 가져오기를 취소한 이슈를 다른 카드에 연결하면, 숨겨 둔 카드는 필요 없다.
			deletion.delete(teamId, existing.getId());
			existing = null;
		}
		if (existing != null) {
			existing.setHidden(false);
			if (!existing.getGitHubIssue().sameIssue(issue) || (cardId != null && !existing.getId().equals(cardId))) {
				throw githubConflict("이 이슈는 이미 다른 연결에 사용 중입니다.");
			}
			return toViews(caller, teamId, List.of(existing)).getFirst();
		}
		if (!issue.isOpen()) {
			throw githubConflict("열린 GitHub 이슈만 연결할 수 있습니다.");
		}
		WorkCard card = cardId == null ? newImportedCard(caller, teamId) : lockCard(caller, cardId);
		requireLocalCard(card);
		card.linkGitHubIssue(issue);
		return toViews(caller, teamId, List.of(card)).getFirst();
	}

	/** 한꺼번에 가져오기 결과. {@code created}는 새로 만든 카드 수, {@code existing}은 이미 카드가 있어 건너뛴 이슈 수. */
	public record ImportResult(int created, int existing) {
	}

	/**
	 * 열린 GitHub 이슈 여러 개를 한 번에 새 카드로 가져온다. 이미 카드가 있는 이슈는 건너뛰므로 여러 번 눌러도 카드가 겹치지 않는다. 개인
	 * 키로 가져왔으면 그 팀원이 만든 사람이다.
	 */
	@Transactional
	public ImportResult importGitHubIssues(Caller caller, UUID teamId, List<GitHubIssue> issues) {
		caller.requireTeam(teamId);
		cards.lockGitHubLinks(teamId);
		int created = 0;
		int existing = 0;
		for (GitHubIssue issue : issues) {
			if (!issue.isOpen()) {
				continue;
			}
			WorkCard card = cards.findByTeamIdAndGithubIssueRepositoryIdAndGithubIssueNumber(teamId, issue.repositoryId(),
					issue.number()).orElse(null);
			if (card != null) {
				if (card.isHidden()) {
					card.setHidden(false);
					created++;
				}
				else {
					existing++;
				}
				continue;
			}
			newImportedCard(caller, teamId).linkGitHubIssue(issue);
			created++;
		}
		return new ImportResult(created, existing);
	}

	/**
	 * 이슈 가져오기를 취소한다: 아직 시작하지 않은 이슈 카드를 계획판에서 뺀다. 시작했거나 기록이 붙은 카드는 건너뛴다. 카드를 지우지 않고
	 * 숨기므로 정기 동기화가 다시 만들지 않고, 다시 가져오거나 작업이 시작되면 그대로 돌아온다.
	 * @return 뺀 카드 수
	 */
	@Transactional
	public int cancelImport(Caller caller, UUID teamId, java.util.Collection<UUID> cardIds) {
		caller.requireTeam(teamId);
		cards.lockGitHubLinks(teamId);
		int hidden = 0;
		for (UUID cardId : new java.util.LinkedHashSet<>(cardIds)) {
			WorkCard card = cards.findByIdAndTeamId(cardId, teamId).orElse(null);
			if (card == null || card.getGitHubIssue() == null || card.isHidden() || card.shownStatus() != CardStatus.TODO
					|| deletion.hasRecords(teamId, cardId)) {
				continue;
			}
			card.setHidden(true);
			hidden++;
		}
		return hidden;
	}

	/**
	 * GitHub Action이 이슈 열림·수정·닫힘 때 부른다(연동 키). 이슈의 카드가 있으면 최신 이슈로 맞추고, 없으면 열린 이슈일 때만 새 카드를
	 * 만든다. 카드가 없는 닫힌 이슈는 아무것도 하지 않고 빈 값을 돌려준다.
	 */
	@Transactional
	public Optional<CardView> syncGitHubIssue(Caller caller, GitHubIssue issue) {
		UUID teamId = caller.teamId();
		caller.requireTeamOrIntegrationKey(teamId);
		cards.lockGitHubLinks(teamId);
		WorkCard existing = cards.findByTeamIdAndGithubIssueRepositoryIdAndGithubIssueNumber(
				teamId, issue.repositoryId(), issue.number()).orElse(null);
		if (existing != null) {
			GitHubIssue current = existing.getGitHubIssue();
			if (!current.sameIssue(issue)) {
				throw githubConflict("이 이슈 번호는 이미 다른 GitHub 이슈와 연결돼 있습니다.");
			}
			if (!issue.updatedAt().isBefore(current.updatedAt())) {
				applyGitHubIssue(teamId, existing, issue);
			}
			return Optional.of(toViews(caller, teamId, List.of(existing)).getFirst());
		}
		if (!issue.isOpen()) {
			return Optional.empty();
		}
		WorkCard card = cards.save(new WorkCard(teamId, cards.nextNumber(teamId), "GitHub 이슈로 가져온 작업", null, null,
				null, "", clock.instant()));
		card.linkGitHubIssue(issue);
		return Optional.of(toViews(caller, teamId, List.of(card)).getFirst());
	}

	/** 카드가 열린 이슈로 알고 있는 이슈들(번호별). 정기 동기화가 저장소의 열린 이슈 목록과 견준다. */
	Map<Integer, GitHubIssue> knownOpenIssues(UUID teamId, long repositoryId) {
		return cards.findByTeamIdAndGithubIssueRepositoryIdAndGithubIssueState(teamId, repositoryId, "open")
			.stream()
			.map(WorkCard::getGitHubIssue)
			.collect(Collectors.toMap(GitHubIssue::number, Function.identity()));
	}

	/**
	 * 열린 PR에 맞춰 이슈 카드를 옮긴다. 리뷰를 받는 PR이 있으면 리뷰 중, Draft PR이면 진행 중이고, PR이 머지되지 않고 닫혀 이슈가 열린 채면 리뷰
	 * 중에서 진행 중으로 돌아온다.
	 * @return 옮긴 카드 수
	 */
	@Transactional
	public int applyPullRequests(UUID teamId, long repositoryId, Map<Integer, Boolean> pullRequests) {
		cards.lockGitHubLinks(teamId);
		int moved = 0;
		for (WorkCard card : cards.findByTeamIdAndGithubIssueRepositoryIdAndGithubIssueState(teamId, repositoryId,
				"open")) {
			Boolean ready = pullRequests.get(card.getGitHubIssue().number());
			CardStatus before = card.getStatus();
			CardStatus after = ready == null ? (before == CardStatus.IN_REVIEW ? CardStatus.IN_PROGRESS : before)
					: ready ? CardStatus.IN_REVIEW : CardStatus.IN_PROGRESS;
			if (after != before) {
				card.moveTo(after, clock.instant());
				activities.save(CardActivity.statusChanged(teamId, card.getId(), null, before.name(), after.name(),
						clock.instant()));
				moved++;
			}
		}
		return moved;
	}

	/**
	 * GitHub에서 삭제된 이슈의 카드를 정리한다. 기록이 없는 카드는 지우고, AI 세션·댓글·리뷰가 붙은 카드는 기록을 잃지 않게 완료로 옮긴다.
	 */
	@Transactional
	public void removeDeletedIssue(UUID teamId, long repositoryId, int number) {
		cards.lockGitHubLinks(teamId);
		WorkCard card = cards.findByTeamIdAndGithubIssueRepositoryIdAndGithubIssueNumber(teamId, repositoryId, number)
			.orElse(null);
		if (card == null) {
			return;
		}
		if (deletion.hasRecords(teamId, card.getId())) {
			GitHubIssue i = card.getGitHubIssue();
			applyGitHubIssue(teamId, card, new GitHubIssue(i.repositoryId(), i.id(), i.number(), i.title(), "closed",
					i.assignees(), i.url(), i.updatedAt()));
			return;
		}
		deletion.delete(teamId, card.getId());
	}

	@Transactional
	public CardView refreshGitHubIssue(Caller caller, UUID cardId, GitHubIssue expected, GitHubIssue issue) {
		cards.lockGitHubLinks(caller.teamId());
		WorkCard card = lockCard(caller, cardId);
		GitHubIssue current = card.getGitHubIssue();
		if (current == null || !current.sameIssue(expected) || !current.sameIssue(issue)) {
			throw githubConflict("카드의 GitHub 이슈 연결이 바뀌었습니다.");
		}
		if (!issue.updatedAt().isBefore(current.updatedAt())) {
			applyGitHubIssue(caller.teamId(), card, issue);
		}
		return toViews(caller, caller.teamId(), List.of(card)).getFirst();
	}

	private void applyGitHubIssue(UUID teamId, WorkCard card, GitHubIssue issue) {
		CardStatus before = card.shownStatus();
		card.linkGitHubIssue(issue);
		CardStatus after = card.shownStatus();
		if (after != before) {
			activities.save(CardActivity.statusChanged(teamId, card.getId(), null, before.name(), after.name(),
					clock.instant()));
		}
	}

	@Transactional
	public CardView disconnectGitHubIssue(Caller caller, UUID cardId) {
		cards.lockGitHubLinks(caller.teamId());
		WorkCard card = lockCard(caller, cardId);
		card.linkGitHubIssue(null);
		return toViews(caller, caller.teamId(), List.of(card)).getFirst();
	}

	private WorkCard lockCard(Caller caller, UUID cardId) {
		return cards.findByIdAndTeamId(cardId, caller.teamId())
			.orElseThrow(() -> cards.existsById(cardId) ? ApiException.forbidden("이 팀의 키가 아닙니다.")
					: ApiException.notFound("카드를 찾을 수 없습니다."));
	}

	private static void requireLocalCard(WorkCard card) {
		if (card.getGitHubIssue() != null) {
			throw githubConflict("연결된 카드의 상태와 담당자는 GitHub에서 바꿔 주세요. 다른 이슈를 연결하려면 먼저 연결을 해제해 주세요.");
		}
	}

	private static ApiException githubConflict(String message) {
		return new ApiException(HttpStatus.CONFLICT, message);
	}

	/**
	 * 카드를 지운다. 댓글·활동·PR 리뷰·겹침 기록도 같이 지우고, 이 카드에 붙은 AI 세션은 남기되 연결만 푼다. 팀 키나 그 팀
	 * 팀원의 개인 키로만(연동 키는 안 됨). 감사 기록에 번호와 제목을 남긴다. GitHub 이슈에서 만든 카드는 이슈가 열린 채로
	 * 바뀌면 다시 만들어질 수 있어 이슈를 닫는 쪽이 낫다.
	 */
	@Transactional
	public void delete(Caller caller, UUID cardId) {
		if (!caller.isMember() && caller.kind() != Caller.Kind.TEAM) {
			throw ApiException.forbidden("카드는 팀 키나 팀원 개인 키로만 지울 수 있습니다.");
		}
		WorkCard card = lockCard(caller, cardId);
		requireCreatorOrTeamKey(caller, card, "지울");
		sessions.unlinkCard(card.getTeamId(), cardId);
		deletion.delete(card.getTeamId(), cardId);
		audit.record(caller, AuditLog.Action.CARD_DELETED, "#" + card.getNumber(), card.shownTitle());
	}

	/**
	 * 카드 제목과 설명을 고친다. 지우기와 같이 만든 본인(개인 키)이나 팀 키만 고친다. GitHub 이슈와 연결된 카드는 제목이 이슈를 따르므로
	 * GitHub에서 고친다.
	 */
	@Transactional
	public CardView edit(Caller caller, UUID cardId, String rawTitle, String rawDescription) {
		if (!caller.isMember() && caller.kind() != Caller.Kind.TEAM) {
			throw ApiException.forbidden("카드는 팀 키나 팀원 개인 키로만 고칠 수 있습니다.");
		}
		WorkCard card = lockCard(caller, cardId);
		requireCreatorOrTeamKey(caller, card, "고칠");
		if (card.getGitHubIssue() != null) {
			throw githubConflict("GitHub 이슈와 연결된 카드의 제목은 GitHub에서 고쳐 주세요.");
		}
		String title = rawTitle == null ? "" : rawTitle.strip();
		if (title.isEmpty()) {
			throw ApiException.badRequest("카드 제목을 입력해 주세요.");
		}
		card.rename(title, cleanDescription(rawDescription), clock.instant());
		return toViews(caller, card.getTeamId(), List.of(card)).getFirst();
	}

	/** 개인 키는 자기가 만든 카드만 고치고 지운다. 팀 키는 팀 관리용이라 모든 카드(만든 사람이 없는 카드 포함)를 다룬다. */
	private static void requireCreatorOrTeamKey(Caller caller, WorkCard card, String verb) {
		if (caller.isMember() && !caller.memberId().equals(card.getCreatedBy())) {
			throw ApiException.forbidden("카드는 만든 사람만 " + verb + " 수 있어요. 만든 사람에게 부탁하거나 팀 키로 해 주세요.");
		}
	}

	/** 상태를 옮긴다. 진행 중 카드는 담당자 한 명이 있어야 한다. */
	@Transactional
	public CardView move(Caller caller, UUID cardId, CardStatus status) {
		if (status == null) {
			throw ApiException.badRequest("status가 필요합니다.");
		}
		WorkCard card = lockCard(caller, cardId);
		requireLocalCard(card);
		if (status == CardStatus.IN_PROGRESS && card.getAssigneeId() == null) {
			throw ApiException.badRequest("진행 중으로 옮기려면 담당자가 필요합니다.");
		}
		CardStatus previous = card.getStatus();
		card.moveTo(status, clock.instant());
		if (previous != status) {
			activities.save(CardActivity.statusChanged(card.getTeamId(), cardId,
					caller.isMember() ? caller.memberId() : null, previous.name(), status.name(), clock.instant()));
		}
		return toViews(caller, card.getTeamId(), List.of(card)).getFirst();
	}

	/** 담당자를 바꾸고 활동 기록에 남긴다. {@code assigneeId}가 {@code null}이면 담당자를 비운다. */
	@Transactional
	public CardView reassign(Caller caller, UUID cardId, UUID assigneeId) {
		WorkCard card = lockCard(caller, cardId);
		requireLocalCard(card);
		if (assigneeId != null && activeMemberMap(card.getTeamId()).get(assigneeId) == null) {
			throw ApiException.badRequest("담당자는 이 팀의 팀원이어야 합니다.");
		}
		if (assigneeId == null && card.getStatus() == CardStatus.IN_PROGRESS) {
			throw ApiException.badRequest("진행 중 카드는 담당자가 필요합니다.");
		}
		UUID previous = card.getAssigneeId();
		if (!Objects.equals(previous, assigneeId)) {
			card.assignTo(assigneeId, clock.instant());
			activities.save(CardActivity.assigneeChanged(card.getTeamId(), cardId,
					caller.isMember() ? caller.memberId() : null, previous, assigneeId, clock.instant()));
		}
		return toViews(caller, card.getTeamId(), List.of(card)).getFirst();
	}

	/**
	 * PR 코멘트용 Markdown. 팀 키로만 읽고, 카드 번호는 키의 팀 안에서 찾는다. 이미 저장된 요약·테스트 기록만 쓰고 프롬프트 원문은 넣지 않는다.
	 */
	/** 브랜치 이름(카드 번호 또는 팀 정규식의 이슈 번호)으로 카드를 찾아 PR 요약 Markdown을 만든다. */
	public String prSummaryOfBranch(Caller caller, String branch) {
		UUID teamId = caller.teamId();
		caller.requireTeamOrIntegrationKey(teamId);
		WorkCard card = branchCards.find(teamId, branch)
			.orElseThrow(() -> ApiException.notFound("브랜치에 맞는 카드를 찾을 수 없습니다."));
		return prSummary(caller, teamId, card.getNumber());
	}

	public String prSummary(Caller caller, UUID teamId, int number) {
		caller.requireTeamOrIntegrationKey(teamId);
		WorkCard card = cards.findByTeamIdAndNumber(teamId, number)
			.orElseThrow(() -> ApiException.notFound("카드 #" + number + "를 찾을 수 없습니다."));
		MemberInfo assignee = card.getAssigneeId() == null ? null : memberMap(teamId).get(card.getAssigneeId());
		List<SessionViews.Item> linked = sessions.listByCards(caller, teamId, List.of(card.getId()))
			.getOrDefault(card.getId(), List.of());
		// 연동 키는 저장소별 키가 아니므로 외부 이슈의 메타데이터는 이 경계로 보내지 않는다.
		return PrSummaryMarkdown.render(card.getNumber(), card.getTitle(), assignee == null ? null : assignee.name(),
				linked);
	}

	/**
	 * 매일 진행 요약용: {@code since} 이후 상태가 바뀐 카드(오래된 순). 같은 카드가 여러 번 움직였으면
	 * 처음 상태 → 최종 상태 한 줄로 합치고, 제자리로 돌아온 경우({@code from == to})는 뺀다.
	 * 이미 완료된 카드(닫힌 GitHub 이슈 포함)는 완료 이전 중간 상태가 아니라 완료로 맞춘다.
	 */
	public List<BoardDigest.CardMove> statusChangesSince(UUID teamId, Instant since) {
		List<CardActivity> moves = activities
			.findByTeamIdAndKindAndOccurredAtGreaterThanEqualOrderByOccurredAtAsc(teamId, CardActivity.STATUS_CHANGED,
					since);
		Map<UUID, WorkCard> byId = cardMap(moves.stream().map(CardActivity::getCardId).toList());
		Map<UUID, BoardDigest.CardMove> rolled = new LinkedHashMap<>();
		for (CardActivity a : moves) {
			WorkCard c = byId.get(a.getCardId());
			if (c == null) {
				continue;
			}
			CardStatus from = CardStatus.valueOf(a.getFromStatus());
			CardStatus to = CardStatus.valueOf(a.getToStatus());
			BoardDigest.CardMove prev = rolled.get(c.getId());
			rolled.put(c.getId(), new BoardDigest.CardMove(c.getNumber(), c.shownTitle(),
					prev != null ? prev.from() : from, to, a.getOccurredAt()));
		}
		List<BoardDigest.CardMove> result = new ArrayList<>();
		for (Map.Entry<UUID, BoardDigest.CardMove> entry : rolled.entrySet()) {
			WorkCard c = byId.get(entry.getKey());
			BoardDigest.CardMove m = entry.getValue();
			CardStatus finalTo = c.shownStatus() == CardStatus.DONE ? CardStatus.DONE : m.to();
			if (m.from() != finalTo) {
				result.add(new BoardDigest.CardMove(m.number(), m.title(), m.from(), finalTo, m.at()));
			}
		}
		return result;
	}

	/** 매일 진행 요약용: {@code since} 이후 생긴 겹침(오래된 순). */
	public List<BoardDigest.OverlapNote> overlapsSince(UUID teamId, Instant since) {
		List<CardOverlap> found = overlaps.findByTeamIdAndDetectedAtGreaterThanEqualOrderByDetectedAtAsc(teamId, since);
		if (found.isEmpty()) {
			return List.of();
		}
		Map<UUID, MemberInfo> members = memberMap(teamId);
		Map<UUID, WorkCard> byId = cardMap(found.stream().map(CardOverlap::getTargetCardId).toList());
		return found.stream().filter(o -> byId.containsKey(o.getTargetCardId())).map(o -> {
			WorkCard c = byId.get(o.getTargetCardId());
			MemberInfo src = members.get(o.getSourceMemberId());
			MemberInfo tgt = members.get(o.getTargetMemberId());
			List<String> files = o.getFiles() == null ? List.of()
					: Arrays.stream(o.getFiles().split("[\\n,]")).map(String::strip).filter(f -> !f.isEmpty()).toList();
			return new BoardDigest.OverlapNote(src == null ? "?" : src.name(), tgt == null ? "?" : tgt.name(),
					c.getNumber(), c.shownTitle(), files, o.isTargetHumanWork(), o.getDetectedAt());
		}).toList();
	}

	private Map<UUID, WorkCard> cardMap(List<UUID> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		return cards.findAllById(ids.stream().distinct().toList())
			.stream()
			.collect(Collectors.toMap(WorkCard::getId, Function.identity()));
	}

	static List<String> cleanScope(List<String> raw) {
		if (raw == null) {
			return List.of();
		}
		List<String> cleaned = raw.stream()
			.filter(p -> p != null)
			.flatMap(p -> Arrays.stream(p.split("[\\n,]")))
			.map(String::strip)
			.filter(p -> !p.isEmpty())
			.distinct()
			.toList();
		if (cleaned.size() > MAX_SCOPE_PATTERNS || cleaned.stream().anyMatch(p -> p.length() > MAX_PATTERN_LENGTH)) {
			throw ApiException.badRequest("파일 범위는 패턴 " + MAX_SCOPE_PATTERNS + "개, 패턴당 " + MAX_PATTERN_LENGTH
					+ "자까지 쓸 수 있습니다.");
		}
		return cleaned;
	}

	static String cleanDescription(String raw) {
		if (raw == null) {
			return null;
		}
		String stripped = raw.strip();
		if (stripped.isEmpty()) {
			return null;
		}
		if (stripped.length() > MAX_DESCRIPTION_LENGTH) {
			throw ApiException.badRequest("카드 설명은 " + MAX_DESCRIPTION_LENGTH + "자까지 쓸 수 있습니다.");
		}
		return stripped;
	}

	/**
	 * 팀원을 내보내면(team/01) 그 팀원이 맡은 카드를 담당 없음으로 바꾸고 활동에 남긴다(팀 키로 바꾼 것처럼 바꾼 사람은 비움). 같은 트랜잭션에서
	 * 돈다.
	 */
	@org.springframework.context.event.EventListener
	@Transactional
	void on(dev.teamai.team.MemberRemoved e) {
		for (WorkCard card : cards.findByTeamIdAndAssigneeId(e.teamId(), e.memberId())) {
			card.assignTo(null, e.removedAt());
			activities.save(CardActivity.assigneeChanged(e.teamId(), card.getId(), null, e.memberId(), null,
					e.removedAt()));
		}
	}

	private Map<UUID, MemberInfo> activeMemberMap(UUID teamId) {
		return teams.activeMembers(teamId).stream().collect(Collectors.toMap(MemberInfo::id, Function.identity()));
	}

	/** GitHub 이슈의 담당자 중 GitHub 아이디를 등록한 지금 팀원(대소문자 무시). 담당자 순서대로 처음 맞는 사람, 없거나 모두의 일(공통)이면 {@code null}. */
	private static MemberInfo githubAssignee(Map<UUID, MemberInfo> members, GitHubIssue issue) {
		if (assignedToEveryone(members, issue)) {
			return null;
		}
		for (String login : issue.assignees()) {
			for (MemberInfo m : members.values()) {
				if (!m.removed() && m.githubLogin() != null && m.githubLogin().equalsIgnoreCase(login)) {
					return m;
				}
			}
		}
		return null;
	}

	/** 지금 팀원이 두 명 이상이고 모두 담당자면 한 사람의 일이 아니라 공통이다. */
	private static boolean assignedToEveryone(Map<UUID, MemberInfo> members, GitHubIssue issue) {
		List<MemberInfo> active = members.values().stream().filter(m -> !m.removed()).toList();
		return active.size() > 1 && active.stream()
			.allMatch(m -> m.githubLogin() != null && issue.assignees().stream().anyMatch(m.githubLogin()::equalsIgnoreCase));
	}

	private Map<UUID, MemberInfo> memberMap(UUID teamId) {
		return teams.members(teamId).stream().collect(Collectors.toMap(MemberInfo::id, Function.identity()));
	}

	private List<CardView> toViews(Caller caller, UUID teamId, List<WorkCard> found) {
		if (found.isEmpty()) {
			return List.of();
		}
		Map<UUID, MemberInfo> members = memberMap(teamId);
		List<UUID> cardIds = found.stream().map(WorkCard::getId).toList();
		Map<UUID, List<SessionViews.Item>> byCard = sessions.listByCards(caller, teamId, cardIds);
		Map<UUID, List<CardView.Overlap>> overlapsByCard = overlapsByCard(cardIds, members);
		Map<UUID, List<CardView.Activity>> activitiesByCard = activitiesByCard(cardIds, members);
		return found.stream().map(c -> {
			List<CardView.AgentSession> linked = byCard.getOrDefault(c.getId(), List.of())
				.stream()
				.map(BoardService::toAgentSession)
				.toList();
			// 담당자 칸의 AI 세션 연결 상태에는 직접 작업 커밋을 쓰지 않는다.
			CardView.AgentSession representative = linked.stream()
				.filter(CardView.AgentSession::active)
				.findFirst()
				.or(() -> linked.stream().filter(s -> s.commit() == null).findFirst())
				.orElse(null);
			MemberInfo m = c.getAssigneeId() == null ? null : members.get(c.getAssigneeId());
			CardView.Assignee assignee = m == null ? null
					: new CardView.Assignee(m.id(), m.name(), m.agent(), representative);
			List<CardView.Overlap> cardOverlaps = overlapsByCard.getOrDefault(c.getId(), List.of());
			List<CardView.Activity> cardActivities = activitiesByCard.getOrDefault(c.getId(), List.of());
			CardView.Handoff handoff = handoff(c, byCard.getOrDefault(c.getId(), List.of()), cardOverlaps,
					cardActivities);
			GitHubIssue issue = c.getGitHubIssue();
			if (issue != null) {
				// GitHub 이슈 카드의 담당자는 GitHub 담당자를 따른다: 웹 내 설정의 GitHub 아이디가 첫 담당자와 같은 팀원.
				MemberInfo gm = githubAssignee(members, issue);
				assignee = gm == null ? null : new CardView.Assignee(gm.id(), gm.name(), gm.agent(), representative);
			}
			String title = c.shownTitle();
			CardStatus status = c.shownStatus();
			return new CardView(c.getId(), c.getTeamId(), c.getNumber(), title, c.getDescription(), status,
					assignee, c.getDueDate(), splitLines(c.getFileScope()), linked,
					cardOverlaps, cardActivities, handoff, c.getCreatedAt(), c.getUpdatedAt(), latestArchCheck(linked),
					null, null, issue, c.getCreatedBy());
		}).toList();
	}

	private static ArchCheckResult latestArchCheck(List<CardView.AgentSession> linked) {
		return linked.stream()
			.map(CardView.AgentSession::archCheck)
			.filter(Objects::nonNull)
			.max(java.util.Comparator.comparing(ArchCheckResult::checkedAt))
			.orElse(null);
	}

	/** 지금 담당자가 아닌 팀원의 연결 세션이 있으면 그 요약·바뀐 파일과 카드 기록을 길이 제한 안에서 모은다. */
	static CardView.Handoff handoff(WorkCard card, List<SessionViews.Item> linked, List<CardView.Overlap> overlaps,
			List<CardView.Activity> activities) {
		List<SessionViews.Item> previous = linked.stream()
			.filter(s -> !s.memberId().equals(card.getAssigneeId()))
			.limit(HANDOFF_SESSIONS)
			.toList();
		if (previous.isEmpty()) {
			return null;
		}
		java.util.LinkedHashSet<String> files = new java.util.LinkedHashSet<>();
		previous.forEach(s -> files.addAll(s.changedFiles()));
		List<String> shown = files.stream().limit(HANDOFF_FILES).toList();
		List<CardView.HandoffSession> sessions = previous.stream()
			.map(s -> new CardView.HandoffSession(s.sessionId(), s.memberName(), s.summary(), s.lastEventAt(),
					s.changedFiles().stream().limit(HANDOFF_FILES).toList(), s.structured(), s.commit()))
			.toList();
		return new CardView.Handoff(card.getDescription(), sessions, shown, files.size() - shown.size(),
				overlaps.stream().limit(HANDOFF_RECORDS).toList(),
				activities.stream().limit(HANDOFF_RECORDS).toList());
	}

	/** 카드 X의 겹침: X가 상대 카드였던 기록(상대 = 세션 팀원)과 X에 연결된 세션이 낸 기록(상대 = 상대 카드 담당자). */
	private Map<UUID, List<CardView.Overlap>> overlapsByCard(List<UUID> cardIds, Map<UUID, MemberInfo> members) {
		List<CardOverlap> rows = overlaps.findTouchingCards(cardIds);
		if (rows.isEmpty()) {
			return Map.of();
		}
		Map<UUID, String> titles = titles(rows.stream()
			.flatMap(o -> Stream.of(o.getTargetCardId(), o.getSourceCardId()))
			.filter(Objects::nonNull)
			.distinct()
			.toList());
		Map<UUID, List<CardView.Overlap>> result = new HashMap<>();
		for (CardOverlap o : rows) {
			List<String> files = splitLines(o.getFiles());
			if (o.isTargetHumanWork()) {
				// 상대가 직접 작업이면 겹침은 세션 쪽 카드에만 보인다.
				if (o.getSourceCardId() != null) {
					result.computeIfAbsent(o.getSourceCardId(), k -> new ArrayList<>())
						.add(new CardView.Overlap(o.getDetectedAt(), o.getTargetMemberId(),
								memberName(members, o.getTargetMemberId()), null, null, files, true));
				}
				continue;
			}
			result.computeIfAbsent(o.getTargetCardId(), k -> new ArrayList<>())
				.add(new CardView.Overlap(o.getDetectedAt(), o.getSourceMemberId(),
						memberName(members, o.getSourceMemberId()), o.getSourceCardId(),
						o.getSourceCardId() == null ? null : titles.get(o.getSourceCardId()), files));
			if (o.getSourceCardId() != null) {
				result.computeIfAbsent(o.getSourceCardId(), k -> new ArrayList<>())
					.add(new CardView.Overlap(o.getDetectedAt(), o.getTargetMemberId(),
							memberName(members, o.getTargetMemberId()), o.getTargetCardId(),
							titles.get(o.getTargetCardId()), files));
			}
		}
		return result;
	}

	private Map<UUID, List<CardView.Activity>> activitiesByCard(List<UUID> cardIds, Map<UUID, MemberInfo> members) {
		List<CardActivity> rows = activities.findByCardIdInOrderByOccurredAtDesc(cardIds)
			.stream()
			.filter(a -> !CardActivity.STATUS_CHANGED.equals(a.getKind()))
			.toList();
		if (rows.isEmpty()) {
			return Map.of();
		}
		Map<UUID, String> titles = titles(
				rows.stream().map(CardActivity::getWithCardId).filter(Objects::nonNull).distinct().toList());
		Map<UUID, List<CardView.Activity>> result = new HashMap<>();
		for (CardActivity a : rows) {
			result.computeIfAbsent(a.getCardId(), k -> new ArrayList<>())
				.add(new CardView.Activity(a.getOccurredAt(), a.getKind(), a.getMemberId(),
						a.getMemberId() == null ? null : memberName(members, a.getMemberId()), a.getWithCardId(),
						a.getWithCardId() == null ? null : titles.get(a.getWithCardId()),
						a.getWithMemberId() == null ? null : memberName(members, a.getWithMemberId()),
						a.getFilePath(), a.getFromMemberId() == null ? null : memberName(members, a.getFromMemberId()),
						a.getToMemberId() == null ? null : memberName(members, a.getToMemberId())));
		}
		return result;
	}

	private Map<UUID, String> titles(List<UUID> cardIds) {
		return cards.findAllById(cardIds).stream().collect(Collectors.toMap(WorkCard::getId, WorkCard::shownTitle));
	}

	private static String memberName(Map<UUID, MemberInfo> members, UUID memberId) {
		MemberInfo m = memberId == null ? null : members.get(memberId);
		return m == null ? "(알 수 없음)" : m.name();
	}

	private static List<String> splitLines(String joined) {
		return joined == null || joined.isEmpty() ? List.of() : List.of(joined.split("\n"));
	}

	private static CardView.AgentSession toAgentSession(SessionViews.Item s) {
		return new CardView.AgentSession(s.id(), s.sessionId(), s.memberName(), s.agent(), !s.closed(), s.summary(),
				s.lastEventAt(), s.structured(), s.changedFiles().size(), s.testsPassed(), s.testsFailed(),
				s.durationSeconds(), s.archCheck(), s.commit(), s.memberId());
	}

}
