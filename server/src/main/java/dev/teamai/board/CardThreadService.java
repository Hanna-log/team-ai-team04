package dev.teamai.board;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.board.internal.CardActivity;
import dev.teamai.board.internal.CardActivityRepository;
import dev.teamai.board.internal.CardComment;
import dev.teamai.board.internal.CardCommentRepository;
import dev.teamai.board.internal.WorkCard;
import dev.teamai.board.internal.WorkCardRepository;
import dev.teamai.common.ApiException;
import dev.teamai.common.SecretMasker;
import dev.teamai.team.Caller;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamService;

/**
 * 카드 대화. 같은 팀의 팀 키와 개인 키 모두 읽고, 댓글은 개인 키로만 쓰며 쓴 사람만 고치고 지운다. 자동 항목은 새로 저장하지 않고
 * {@link BoardService#get}이 모은 기록과 상태 이동 기록을 섞는다. 쿼리 수는 기록 수와 상관없이 일정하다.
 */
@Service
@Transactional(readOnly = true)
public class CardThreadService {

	public static final int MAX_COMMENT_LENGTH = 2_000;

	static final int EXCERPT_LENGTH = 100;

	private final BoardService board;

	private final WorkCardRepository cards;

	private final CardActivityRepository activities;

	private final CardCommentRepository comments;

	private final TeamService teams;

	private final ApplicationEventPublisher events;

	private final dev.teamai.session.SessionService sessions;

	private final Clock clock;

	private final ReviewService reviews;

	CardThreadService(BoardService board, WorkCardRepository cards, CardActivityRepository activities,
			CardCommentRepository comments, TeamService teams, ApplicationEventPublisher events,
			dev.teamai.session.SessionService sessions, ReviewService reviews, Optional<Clock> clock) {
		this.board = board;
		this.reviews = reviews;
		this.sessions = sessions;
		this.cards = cards;
		this.activities = activities;
		this.comments = comments;
		this.teams = teams;
		this.events = events;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	public CardThread thread(Caller caller, UUID cardId) {
		CardView card = board.get(caller, cardId);
		Map<UUID, MemberInfo> members = members(card.teamId());
		List<CardThread.Item> items = new ArrayList<>();
		// 다른 팀원 세션의 시각은 날짜로 묶여 있어 그대로 줄 세우면 그날 맨 앞으로 간다. 순서는 실제 시각으로 정한다.
		Map<UUID, Instant> sessionTimes = card.sessions().isEmpty() ? Map.of()
				: sessions.lastEventTimes(card.teamId(), cardId);
		Map<CardThread.Item, Instant> order = new java.util.IdentityHashMap<>();
		for (CardView.AgentSession s : card.sessions()) {
			String kind = s.commit() != null ? CardThread.COMMIT : CardThread.SESSION;
			int from = items.size();
			items.add(new CardThread.Item(kind, s.lastEventAt(), s.memberName(), s, null, null, null, null, null));
			if (s.archCheck() != null && s.archCheck().checkedAt() != null) {
				items.add(new CardThread.Item(CardThread.ARCH_CHECK, s.archCheck().checkedAt(), s.memberName(), null,
						null, new CardThread.CheckNote(s.archCheck().result(), s.archCheck().kind(), s.sessionId()),
						null, null, null));
			}
			if (!caller.isMember(s.memberId())) {
				items.subList(from, items.size()).forEach(i -> order.put(i, sessionTimes.get(s.id())));
			}
		}
		for (CardView.Overlap o : card.overlaps()) {
			items.add(new CardThread.Item(CardThread.OVERLAP, o.detectedAt(), o.withMemberName(), null, o, null, null,
					null, null));
		}
		for (CardView.Activity a : card.activities()) {
			items.add(new CardThread.Item(a.kind(), a.occurredAt(), a.memberName(), null, null, null, a, null, null));
		}
		for (CardActivity a : activities.findByCardIdAndKindOrderByOccurredAtAsc(cardId, CardActivity.STATUS_CHANGED)) {
			items.add(new CardThread.Item(CardThread.STATUS_CHANGED, a.getOccurredAt(), name(members, a.getMemberId()),
					null, null, null, null,
					new CardThread.StatusMove(CardStatus.valueOf(a.getFromStatus()), CardStatus.valueOf(a.getToStatus())),
					null));
		}
		for (CardComment c : comments.findByCardIdOrderByCreatedAtAsc(cardId)) {
			CardThread.Comment view = view(caller, c, members);
			items.add(new CardThread.Item(CardThread.COMMENT, c.getCreatedAt(), view.memberName(), null, null, null,
					null, null, view));
		}
		for (CardThread.Review r : reviews.forCard(cardId)) {
			items.add(new CardThread.Item(CardThread.REVIEW, r.submittedAt(), r.author(), null, null, null, null, null,
					null, r));
		}
		items.sort(Comparator.comparing((CardThread.Item i) -> order.getOrDefault(i, i.at()), Comparator.nullsFirst(Comparator.naturalOrder())));
		return new CardThread(card.id(), card.number(), items);
	}

	@Transactional
	public CardThread.Comment write(Caller caller, UUID cardId, String body) {
		caller.requireMemberKey();
		WorkCard card = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("카드를 찾을 수 없습니다."));
		caller.requireTeam(card.getTeamId());
		String clean = clean(body);
		CardComment saved = comments
			.save(new CardComment(card.getTeamId(), cardId, caller.memberId(), clean, clock.instant()));
		Map<UUID, MemberInfo> members = members(card.getTeamId());
		List<MemberInfo> active = members.values().stream().filter(m -> !m.removed()).toList();
		boolean everyone = callsEveryone(clean);
		// @전체면 쓴 사람을 뺀 지금 팀원 모두, 아니면 본문에서 부른 사람만.
		List<UUID> called = (everyone ? active : mentioned(clean, active)).stream()
			.map(MemberInfo::id)
			.filter(id -> !id.equals(caller.memberId()))
			.toList();
		if (!called.isEmpty()) {
			events.publishEvent(new CardCommentMentioned(card.getTeamId(), cardId, card.getNumber(), card.shownTitle(),
					name(members, caller.memberId()), called, excerpt(clean), everyone));
		}
		return view(caller, saved, members);
	}

	@Transactional
	public CardThread.Comment edit(Caller caller, UUID commentId, String body) {
		CardComment c = own(caller, commentId);
		c.edit(clean(body), clock.instant());
		return view(caller, c, members(c.getTeamId()));
	}

	@Transactional
	public void delete(Caller caller, UUID commentId) {
		comments.delete(own(caller, commentId));
	}

	private CardComment own(Caller caller, UUID commentId) {
		caller.requireMemberKey();
		CardComment c = comments.findById(commentId)
			.orElseThrow(() -> ApiException.notFound("댓글을 찾을 수 없습니다."));
		caller.requireTeam(c.getTeamId());
		if (!c.getMemberId().equals(caller.memberId())) {
			throw ApiException.forbidden("쓴 사람만 고치거나 지울 수 있습니다.");
		}
		return c;
	}

	static String clean(String raw) {
		String body = raw == null ? "" : raw.replace("\r\n", "\n").replace('\r', '\n').strip();
		if (body.isEmpty()) {
			throw ApiException.badRequest("댓글을 입력해 주세요.");
		}
		if (body.length() > MAX_COMMENT_LENGTH) {
			throw ApiException.badRequest("댓글은 " + MAX_COMMENT_LENGTH + "자까지 쓸 수 있습니다.");
		}
		return SecretMasker.mask(body);
	}

	static String excerpt(String body) {
		String one = body.replaceAll("\\s+", " ").strip();
		return one.length() <= EXCERPT_LENGTH ? one : one.substring(0, EXCERPT_LENGTH - 1) + "…";
	}

	/** {@code @전체}·{@code @everyone}(대소문자 무관): 팀 전체 부르기. 뒤에 글자가 바로 붙으면(@전체회의) 아니다. */
	private static final java.util.regex.Pattern EVERYONE = java.util.regex.Pattern
		.compile("(^|\\s)@(전체|everyone)(?![\\p{L}\\p{N}_])", java.util.regex.Pattern.CASE_INSENSITIVE);

	static boolean callsEveryone(String body) {
		return EVERYONE.matcher(body).find();
	}

	/** 본문의 {@code @이름}과 맞는 팀원. 긴 이름부터 맞춰서 {@code @김예준}이 {@code @김예}로 잘못 잡히지 않게 한다. */
	static List<MemberInfo> mentioned(String body, java.util.Collection<MemberInfo> members) {
		List<MemberInfo> byLength = members.stream()
			.filter(m -> m.name() != null && !m.name().isBlank())
			.sorted(Comparator.comparingInt((MemberInfo m) -> m.name().length()).reversed())
			.toList();
		String rest = body;
		List<MemberInfo> found = new ArrayList<>();
		for (MemberInfo m : byLength) {
			String tag = "@" + m.name();
			if (rest.contains(tag)) {
				found.add(m);
				rest = rest.replace(tag, " ");
			}
		}
		return found;
	}

	private CardThread.Comment view(Caller caller, CardComment c, Map<UUID, MemberInfo> members) {
		return new CardThread.Comment(c.getId(), c.getMemberId(), name(members, c.getMemberId()), c.getBody(),
				c.getCreatedAt(), c.getEditedAt(), caller.isMember(c.getMemberId()),
				mentioned(c.getBody(), members.values()).stream().map(MemberInfo::name).toList());
	}

	private Map<UUID, MemberInfo> members(UUID teamId) {
		return teams.members(teamId).stream().collect(Collectors.toMap(MemberInfo::id, Function.identity()));
	}

	private static String name(Map<UUID, MemberInfo> members, UUID id) {
		if (id == null) {
			return null;
		}
		MemberInfo m = members.get(id);
		return m == null ? "(알 수 없음)" : m.name();
	}

	/**
	 * 카드 하나 읽기({@code GET /api/cards/{id}}). 개인 키면 다음 AI 세션에 넣을 댓글을 붙인다: 그 팀원의 이 카드 마지막 끝난 AI 세션 이후
	 * 댓글, 그런 세션이 없으면 최근 댓글.
	 */
	public CardView cardWithContext(Caller caller, UUID cardId) {
		CardView card = board.get(caller, cardId);
		if (!caller.isMember()) {
			return card;
		}
		Instant since = sessions.listByCards(caller, card.teamId(), List.of(cardId))
			.getOrDefault(cardId, List.of())
			.stream()
			.filter(s -> s.memberId().equals(caller.memberId()) && s.commit() == null && s.closed())
			.map(s -> s.endedAt() != null ? s.endedAt() : s.lastEventAt())
			.filter(java.util.Objects::nonNull)
			.max(Comparator.naturalOrder())
			.orElse(null);
		return card.withContext(recentForContext(cardId, since, members(card.teamId())),
				reviews.todosForContext(cardId, since));
	}

	/**
	 * 개인 키 주인을 {@code @이름}으로 부른 {@code since} 뒤 댓글 가운데 아직 답하지 않은 것(최근 먼저). 그 카드에 부른 뒤 내가 댓글을
	 * 쓰면 답한 것으로 보고 뺀다. 나간 팀원이 쓴 댓글도 뺀다.
	 */
	public List<CardThread.Mention> openMentions(Caller caller, UUID teamId, Instant since) {
		caller.requireTeam(teamId);
		caller.requireMemberKey();
		Map<UUID, MemberInfo> members = members(teamId);
		MemberInfo me = members.get(caller.memberId());
		if (me == null) {
			return List.of();
		}
		List<MemberInfo> active = members.values().stream().filter(m -> !m.removed()).toList();
		List<CardComment> recent = comments.findByTeamIdAndCreatedAtAfterOrderByCreatedAtDesc(teamId, since);
		Map<UUID, Instant> myLastReply = new java.util.HashMap<>();
		for (CardComment c : recent) {
			if (c.getMemberId().equals(me.id())) {
				myLastReply.merge(c.getCardId(), c.getCreatedAt(), (a, b) -> a.isAfter(b) ? a : b);
			}
		}
		List<CardComment> calling = recent.stream()
			.filter(c -> !c.getMemberId().equals(me.id()))
			.filter(c -> members.containsKey(c.getMemberId()) && !members.get(c.getMemberId()).removed())
			.filter(c -> mentioned(c.getBody(), active).stream().anyMatch(m -> m.id().equals(me.id())))
			.filter(c -> {
				Instant replied = myLastReply.get(c.getCardId());
				return replied == null || !replied.isAfter(c.getCreatedAt());
			})
			.toList();
		if (calling.isEmpty()) {
			return List.of();
		}
		Map<UUID, WorkCard> byId = cards.findAllById(calling.stream().map(CardComment::getCardId).distinct().toList())
			.stream()
			.collect(Collectors.toMap(WorkCard::getId, Function.identity()));
		return calling.stream()
			.filter(c -> byId.containsKey(c.getCardId()))
			.map(c -> {
				WorkCard card = byId.get(c.getCardId());
				return new CardThread.Mention(c.getId(),
						new WorkingNowView.CardRef(card.getId(), card.getNumber(), card.shownTitle()), c.getMemberId(),
						name(members, c.getMemberId()), excerpt(c.getBody()), c.getCreatedAt());
			})
			.toList();
	}

	/** 다음 AI 세션에 넣을 댓글: {@code since} 이후(없으면 최근) 최대 10개, 오래된 것 먼저. */
	List<CardThread.ContextComment> recentForContext(UUID cardId, Instant since, Map<UUID, MemberInfo> members) {
		List<CardComment> found = since == null ? comments.findTop10ByCardIdOrderByCreatedAtDesc(cardId)
				: comments.findTop10ByCardIdAndCreatedAtAfterOrderByCreatedAtDesc(cardId, since);
		return found.reversed()
			.stream()
			.map(c -> new CardThread.ContextComment(name(members, c.getMemberId()), c.getCreatedAt(), c.getBody()))
			.toList();
	}

}
