package dev.teamai.alerts;

import java.util.List;
import java.util.stream.Collectors;

import dev.teamai.board.OverlapTargets;

/**
 * 알림 문구 만들기. 파일 경로, 이름, 카드 번호·제목, 검사 이름만 쓴다(프롬프트 원문·코드·검사 요약은 받지도 않는다).
 */
final class AlertMessages {

	static final int MAX_FILES = 10;

	private AlertMessages() {
	}

	/** 사람 이름: 디스코드 아이디가 있으면 앞에 @로 부른다. */
	record Person(String name, String discordId) {

		String call() {
			return discordId == null ? name : "<@" + discordId + "> " + name;
		}
	}

	static String overlap(Person target, String sourceName, String sourceLabel, OverlapTargets.Target t,
			String link) {
		StringBuilder b = new StringBuilder("⚠️ ").append(target.call()).append(' ').append(subject(sourceName))
			.append(' ').append(files(t.files())).append("를 고치기 시작했어요 (")
			.append(sourceLabel).append("). ");
		String owner = target.name() + "의";
		if (t.cardId() != null) {
			b.append(owner).append(" #").append(t.cardNumber()).append(' ').append(t.cardTitle())
				.append(t.scopeOnly() ? " 카드의 건드릴 파일 범위와 겹쳐요." : " 카드와 겹쳐요.");
		}
		else if (t.humanWork()) {
			b.append(subject(target.name())).append(" 직접 작업 중인 파일이에요.");
		}
		else {
			b.append(owner).append(" AI 세션이 고치고 있는 파일이에요.");
		}
		return withLink(b.toString(), link);
	}

	/**
	 * 사람 이름은 적지 않는다. 서버가 아는 사람은 고친 사람이 아니라 바뀐 파일을 받아 AI 세션을 처음 켠 사람이라, pull만 해도 바꾼 사람으로
	 * 보이기 때문이다.
	 */
	static String rulePending(String path, int versionNo, List<Person> others, String link) {
		String calls = others.stream().map(Person::call).collect(Collectors.joining(", "));
		return withLink("📜 공용 규칙 `" + path + "` 내용이 바뀌었어요 (v" + versionNo
				+ "). 확인하고 승인해 주세요" + (calls.isEmpty() ? "." : ": " + calls), link);
	}

	static String checkFailed(Person member, String checkName, OverlapTargets.CardRef card, String link) {
		String where = card == null ? "" : " (#" + card.number() + " " + card.title() + " 카드)";
		return withLink("🚨 " + member.call() + "의 세션이 " + checkName + " 실패인 채로 끝났어요" + where + ".", link);
	}

	/** 카드 댓글 멘션: 댓글 앞부분(비밀은 이미 가림, 100자까지)은 인용으로 붙인다. */
	static String mention(Person target, String authorName, int cardNumber, String cardTitle, String excerpt,
			String link) {
		String quote = excerpt == null ? "" : excerpt.replace('`', '\'').replace("@", "@​");
		return withLink("💬 " + target.call() + " " + subject(authorName) + " #" + cardNumber + " " + cardTitle
				+ " 카드 댓글에서 불렀어요.\n> " + quote, link);
	}

	/** 카드 댓글 {@code @전체}: 팀 채널에 한 번, 쓴 사람을 뺀 팀원을 모두 부른다. */
	static String mentionAll(List<Person> targets, String authorName, int cardNumber, String cardTitle,
			String excerpt, String link) {
		String calls = targets.stream().map(Person::call).collect(Collectors.joining(", "));
		String quote = excerpt == null ? "" : excerpt.replace('`', '\'').replace("@", "@​");
		return withLink("📢 " + calls + " " + subject(authorName) + " #" + cardNumber + " " + cardTitle
				+ " 카드 댓글에서 팀 전체를 불렀어요.\n> " + quote, link);
	}

	static String files(List<String> files) {
		String shown = files.stream().limit(MAX_FILES).map(f -> "`" + f.replace('`', '\'') + "`").collect(Collectors.joining(", "));
		return files.size() > MAX_FILES ? shown + " 외 " + (files.size() - MAX_FILES) + "개" : shown;
	}

	/** 받침에 따라 "이/가"를 붙인다. 한글이 아니면 "이(가)". */
	static String subject(String name) {
		if (name == null || name.isEmpty()) {
			return "누군가가";
		}
		char last = name.charAt(name.length() - 1);
		if (last >= 0xAC00 && last <= 0xD7A3) {
			return name + ((last - 0xAC00) % 28 == 0 ? "가" : "이");
		}
		return name + "이(가)";
	}

	private static String withLink(String text, String link) {
		return link == null ? text : text + "\n" + link;
	}

}
