package dev.teamai.board;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.board.internal.WorkCard;
import dev.teamai.board.internal.WorkCardRepository;
import dev.teamai.common.ApiException;
import dev.teamai.session.SessionService;
import dev.teamai.session.SessionViews;
import dev.teamai.team.Caller;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamService;

/**
 * board 모듈의 공개 API. 같은 팀의 팀 키와 기록 키 모두 카드를 보고, 만들고, 옮길 수 있다.
 */
@Service
@Transactional(readOnly = true)
public class BoardService {

	static final int MAX_SCOPE_PATTERNS = 50;

	static final int MAX_PATTERN_LENGTH = 300;

	static final int MAX_DESCRIPTION_LENGTH = 4_000;

	private final WorkCardRepository cards;

	private final TeamService teams;

	private final SessionService sessions;

	private final Clock clock;

	BoardService(WorkCardRepository cards, TeamService teams, SessionService sessions, Optional<Clock> clock) {
		this.cards = cards;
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
		return toViews(caller, teamId, cards.findByTeamIdOrderByCreatedAtAsc(teamId));
	}

	public CardView get(Caller caller, UUID cardId) {
		WorkCard card = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("카드를 찾을 수 없습니다."));
		caller.requireTeam(card.getTeamId());
		return toViews(caller, card.getTeamId(), List.of(card)).getFirst();
	}

	@Transactional
	public CardView create(Caller caller, UUID teamId, NewCard input) {
		caller.requireTeam(teamId);
		String title = input.title() == null ? "" : input.title().strip();
		if (title.isEmpty()) {
			throw ApiException.badRequest("카드 제목을 입력해 주세요.");
		}
		String description = cleanDescription(input.description());
		if (input.assigneeId() != null && memberMap(teamId).get(input.assigneeId()) == null) {
			throw ApiException.badRequest("담당자는 이 팀의 팀원이어야 합니다.");
		}
		WorkCard card = cards.save(new WorkCard(teamId, title, description, input.assigneeId(), input.dueDate(),
				String.join("\n", cleanScope(input.fileScope())), clock.instant()));
		return toViews(caller, teamId, List.of(card)).getFirst();
	}

	/** 상태를 옮긴다. 진행 중 카드는 담당자 한 명이 있어야 한다. */
	@Transactional
	public CardView move(Caller caller, UUID cardId, CardStatus status) {
		if (status == null) {
			throw ApiException.badRequest("status가 필요합니다.");
		}
		WorkCard card = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("카드를 찾을 수 없습니다."));
		caller.requireTeam(card.getTeamId());
		if (status == CardStatus.IN_PROGRESS && card.getAssigneeId() == null) {
			throw ApiException.badRequest("진행 중으로 옮기려면 담당자가 필요합니다.");
		}
		card.moveTo(status, clock.instant());
		return toViews(caller, card.getTeamId(), List.of(card)).getFirst();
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
		return found.stream().map(c -> {
			List<CardView.AgentSession> linked = byCard.getOrDefault(c.getId(), List.of())
				.stream()
				.map(BoardService::toAgentSession)
				.toList();
			CardView.AgentSession representative = linked.stream()
				.filter(CardView.AgentSession::active)
				.findFirst()
				.or(() -> linked.stream().findFirst())
				.orElse(null);
			MemberInfo m = c.getAssigneeId() == null ? null : members.get(c.getAssigneeId());
			CardView.Assignee assignee = m == null ? null
					: new CardView.Assignee(m.id(), m.name(), m.agent(), representative);
			List<String> scope = c.getFileScope().isEmpty() ? List.of() : List.of(c.getFileScope().split("\n"));
			return new CardView(c.getId(), c.getTeamId(), c.getTitle(), c.getDescription(), c.getStatus(), assignee,
					c.getDueDate(), scope, linked, c.getCreatedAt(), c.getUpdatedAt());
		}).toList();
	}

	private static CardView.AgentSession toAgentSession(SessionViews.Item s) {
		return new CardView.AgentSession(s.id(), s.sessionId(), s.memberName(), s.agent(), !s.closed(), s.summary(),
				s.lastEventAt());
	}

}
