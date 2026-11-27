package dev.teamai.board;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.board.internal.PrReview;
import dev.teamai.board.internal.PrReviewComment;
import dev.teamai.board.internal.PrReviewCommentRepository;
import dev.teamai.board.internal.PrReviewRepository;
import dev.teamai.board.internal.WorkCard;
import dev.teamai.board.internal.WorkCardRepository;
import dev.teamai.common.ApiException;
import dev.teamai.common.SecretMasker;
import dev.teamai.team.Caller;

/**
 * GitHub Action이 보낸 PR 리뷰를 카드에 붙인다(연동 키 전용). 브랜치의 {@code card-N}으로 키의 팀 카드를 찾고, 없으면 저장하지 않는다.
 * GitHub 리뷰 id·의견 id로 한 번만 저장하고, 본문은 비밀을 가리고 길이를 줄인다.
 */
@Service
@Transactional(readOnly = true)
public class ReviewService {

	public static final int MAX_BODY = 4_000;

	public static final int MAX_COMMENTS = 50;

	static final Set<String> STATES = Set.of("APPROVED", "CHANGES_REQUESTED", "COMMENTED");

	private static final Pattern CARD_BRANCH = Pattern.compile("^(?:.*/)?card-(\\d{1,9})(?:-.*)?$");

	private static final Set<String> KNOWN_BOTS = Set.of("coderabbitai", "copilot-pull-request-reviewer");

	private final WorkCardRepository cards;

	private final PrReviewRepository reviews;

	private final PrReviewCommentRepository lineComments;

	private final Clock clock;

	ReviewService(WorkCardRepository cards, PrReviewRepository reviews, PrReviewCommentRepository lineComments,
			Optional<Clock> clock) {
		this.cards = cards;
		this.reviews = reviews;
		this.lineComments = lineComments;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	public record LineComment(Long id, String path, Integer line, String body, Instant createdAt) {
	}

	/** {@code POST /v1/reviews} 본문. {@code authorType}은 GitHub의 user.type(Bot이면 봇). */
	public record IncomingReview(Integer prNumber, String prUrl, String branch, Long reviewId, String author,
			String authorType, String state, String body, Instant submittedAt, List<LineComment> comments) {
	}

	/**
	 * @param stored 이번에 새로 저장한 것(리뷰 1 + 의견 수). 다시 보낸 것은 0.
	 * @param ignored 브랜치에 카드 번호가 없거나 카드가 없어 저장하지 않았으면 true.
	 */
	public record Result(boolean ignored, Integer cardNumber, int stored) {
	}

	static Integer cardNumber(String branch) {
		if (branch == null) {
			return null;
		}
		Matcher m = CARD_BRANCH.matcher(branch.strip());
		return m.matches() ? Integer.valueOf(m.group(1)) : null;
	}

	static boolean isBot(String login, String authorType) {
		String l = login.toLowerCase(Locale.ROOT);
		return "bot".equalsIgnoreCase(authorType) || l.endsWith("[bot]") || KNOWN_BOTS.contains(l);
	}

	static String clean(String raw) {
		if (raw == null) {
			return null;
		}
		String body = raw.replace("\r\n", "\n").replace('\r', '\n').strip();
		if (body.isEmpty()) {
			return null;
		}
		body = SecretMasker.mask(body);
		return body.length() <= MAX_BODY ? body : body.substring(0, MAX_BODY - 1) + "…";
	}

	private static String limit(String value, int max) {
		if (value == null) {
			return null;
		}
		String v = value.strip();
		return v.length() <= max ? v : v.substring(0, max);
	}

	@Transactional
	public Result receive(Caller caller, IncomingReview in) {
		caller.requireIntegrationKey();
		if (in == null || in.reviewId() == null || in.prNumber() == null || in.author() == null
				|| in.author().isBlank()) {
			throw ApiException.badRequest("prNumber, reviewId, author가 필요합니다.");
		}
		String state = in.state() == null ? "COMMENTED" : in.state().strip().toUpperCase(Locale.ROOT);
		if (!STATES.contains(state)) {
			throw ApiException.badRequest("state는 approved, changes_requested, commented 중 하나여야 합니다.");
		}
		Integer number = cardNumber(in.branch());
		Optional<WorkCard> card = number == null ? Optional.empty()
				: cards.findByTeamIdAndNumber(caller.teamId(), number);
		if (card.isEmpty()) {
			return new Result(true, number, 0);
		}
		UUID teamId = caller.teamId();
		UUID cardId = card.get().getId();
		String author = limit(in.author(), 100);
		boolean bot = isBot(author, in.authorType());
		Instant now = clock.instant();
		String prUrl = in.prUrl() != null && in.prUrl().startsWith("https://") ? limit(in.prUrl(), 500) : null;
		int stored = 0;
		PrReview review = reviews.findByTeamIdAndGithubReviewId(teamId, in.reviewId()).orElse(null);
		if (review == null) {
			review = reviews.saveAndFlush(new PrReview(teamId, cardId, in.reviewId(), in.prNumber(), prUrl, author, bot,
					state, clean(in.body()), in.submittedAt() != null ? in.submittedAt() : now, now));
			stored++;
		}
		List<LineComment> list = in.comments() == null ? List.of() : in.comments();
		for (LineComment c : list.subList(0, Math.min(MAX_COMMENTS, list.size()))) {
			String body = c == null ? null : clean(c.body());
			if (body == null || c.id() == null || lineComments.existsByTeamIdAndGithubCommentId(teamId, c.id())) {
				continue;
			}
			lineComments.save(new PrReviewComment(review.getId(), teamId, cardId, c.id(), author, bot,
					limit(c.path(), 500), c.line(), body, c.createdAt() != null ? c.createdAt() : review.getSubmittedAt()));
			stored++;
		}
		return new Result(false, number, stored);
	}

	/** 카드 대화용 리뷰(오래된 것 먼저)와 그 줄 단위 의견. 호출자 검증은 부르는 쪽이 맡는다. */
	List<CardThread.Review> forCard(UUID cardId) {
		List<PrReviewComment> all = lineComments.findByCardIdOrderByCreatedAtAsc(cardId);
		List<CardThread.Review> out = new ArrayList<>();
		for (PrReview r : reviews.findByCardIdOrderBySubmittedAtAsc(cardId)) {
			List<CardThread.ReviewLine> lines = all.stream()
				.filter(c -> c.getReviewId().equals(r.getId()))
				.map(c -> new CardThread.ReviewLine(c.getPath(), c.getLine(), c.getBody(), c.getCreatedAt()))
				.toList();
			out.add(new CardThread.Review(r.getPrNumber(), r.getPrUrl(), r.getAuthorLogin(), r.isBot(), r.getState(),
					r.getBody(), r.getSubmittedAt(), lines));
		}
		return out;
	}

	/** 다음 AI 세션의 '고칠 것': {@code since} 이후(없으면 전부) 수정 요청 본문과 줄 단위 의견, 오래된 것 먼저 최대 30개. */
	List<CardThread.ReviewTodo> todosForContext(UUID cardId, Instant since) {
		List<CardThread.ReviewTodo> out = new ArrayList<>();
		List<PrReview> rs = reviews.findByCardIdOrderBySubmittedAtAsc(cardId);
		for (PrReview r : rs) {
			if ("CHANGES_REQUESTED".equals(r.getState()) && r.getBody() != null && after(r.getSubmittedAt(), since)) {
				out.add(new CardThread.ReviewTodo("CHANGES_REQUESTED", r.getPrNumber(), r.getAuthorLogin(), r.isBot(),
						null, null, r.getBody(), r.getSubmittedAt()));
			}
		}
		for (PrReviewComment c : lineComments.findByCardIdOrderByCreatedAtAsc(cardId)) {
			if (after(c.getCreatedAt(), since)) {
				int pr = rs.stream().filter(r -> r.getId().equals(c.getReviewId())).findFirst().map(PrReview::getPrNumber)
					.orElse(0);
				out.add(new CardThread.ReviewTodo("LINE", pr == 0 ? null : pr, c.getAuthorLogin(), c.isBot(), c.getPath(),
						c.getLine(), c.getBody(), c.getCreatedAt()));
			}
		}
		out.sort(java.util.Comparator.comparing(CardThread.ReviewTodo::at));
		return out.size() <= 30 ? out : out.subList(out.size() - 30, out.size());
	}

	private static boolean after(Instant at, Instant since) {
		return since == null || at.isAfter(since);
	}

	/** 매일 진행 요약용: {@code since} 이후 받은 리뷰 수와 그중 수정 요청 수. */
	public BoardDigest.ReviewCount reviewCountSince(UUID teamId, Instant since) {
		List<PrReview> got = reviews.findByTeamIdAndReceivedAtGreaterThanEqual(teamId, since);
		return new BoardDigest.ReviewCount(got.size(),
				(int) got.stream().filter(r -> "CHANGES_REQUESTED".equals(r.getState())).count());
	}

}
