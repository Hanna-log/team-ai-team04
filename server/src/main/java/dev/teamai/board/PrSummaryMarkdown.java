package dev.teamai.board;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.teamai.session.SessionViews;
import dev.teamai.session.StructuredSummary;

/** PR 코멘트용 Markdown. 서버는 이미 저장된 요약·테스트 기록만 모으고 AI를 부르지 않는다(ADR 0004). */
final class PrSummaryMarkdown {

	static final int MAX_SESSIONS = 10;

	private static final Map<String, String> STATUS = Map.of("done", "완료", "in_progress", "진행 중", "blocked", "막힘");

	private static final Map<String, String> AGENT = Map.of("claude-code", "Claude Code", "codex", "Codex", "antigravity",
			"Antigravity");

	private PrSummaryMarkdown() {
	}

	static String render(int number, String title, String assigneeName, List<SessionViews.Item> sessions) {
		List<String> out = new ArrayList<>();
		out.add("### team-ai 작업 카드 #" + number + " · " + inline(title));
		out.add("");
		out.add("- 담당자: " + (assigneeName == null ? "없음" : inline(assigneeName)));
		out.add("- 연결된 AI 세션: " + sessions.size() + "개");
		if (sessions.isEmpty()) {
			out.add("");
			out.add("_이 카드로 시작한 AI 세션이 아직 없어요._");
		}
		for (SessionViews.Item s : sessions.stream().limit(MAX_SESSIONS).toList()) {
			out.add("");
			session(out, s);
		}
		if (sessions.size() > MAX_SESSIONS) {
			out.add("");
			out.add("_오래된 세션 " + (sessions.size() - MAX_SESSIONS) + "개는 계획판에서 볼 수 있어요._");
		}
		return String.join("\n", out) + "\n";
	}

	private static void session(List<String> out, SessionViews.Item s) {
		StructuredSummary st = s.structured();
		String headline = st != null && st.headline() != null ? st.headline() : "(한 줄 요약 없음)";
		String status = st != null && st.status() != null ? " · " + STATUS.getOrDefault(st.status(), st.status()) : "";
		out.add("#### " + inline(headline) + status);
		out.add("");
		out.add("<sub>" + inline(s.memberName()) + " · " + inline(AGENT.getOrDefault(s.agent(), s.agent())) + " · 바뀐 파일 " + s.changedFiles().size()
				+ "개 · " + duration(s.durationSeconds()) + "</sub>");
		if (st != null) {
			list(out, "한 일", st.done());
			list(out, "결정과 이유", st.decisions());
			list(out, "팀원이 알아야 할 것", st.headsUp());
			list(out, "남은 일", st.remaining());
		}
		else if (s.summary() != null && !s.summary().isBlank()) {
			out.add("");
			for (String line : s.summary().strip().split("\n")) {
				out.add("> " + inline(line));
			}
		}
		out.add("");
		out.add("**테스트:** " + tests(s));
	}

	private static void list(List<String> out, String title, List<String> items) {
		if (items == null || items.isEmpty()) {
			return;
		}
		out.add("");
		out.add("**" + title + "**");
		items.forEach(i -> out.add("- " + inline(i)));
	}

	private static String tests(SessionViews.Item s) {
		if (s.testsPassed() == 0 && s.testsFailed() == 0) {
			return "기록 없음";
		}
		String last = s.lastTestResult() == null ? "" : " (마지막: " + ("passed".equals(s.lastTestResult()) ? "통과" : "실패") + ")";
		return "통과 " + s.testsPassed() + " · 실패 " + s.testsFailed() + last;
	}

	private static String duration(long seconds) {
		return seconds < 60 ? seconds + "초" : seconds / 60 + "분";
	}

	/** 한 줄로 만들고 코멘트를 찾는 표시 문자열·HTML이 끼어들지 않게 꺾쇠를 바꾼다. */
	static String inline(String text) {
		if (text == null) {
			return "";
		}
		return text.replaceAll("\\s+", " ").strip().replace("<", "&lt;").replace(">", "&gt;");
	}

}
