package dev.teamai.intellij.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 서버 {@code GET /api/teams/{teamId}/working-now} 응답 중 확장이 쓰는 부분. 서버의 {@code WorkingNowView}와 같은 이름을 쓴다.
 */
public record WorkingNow(List<Entry> entries, int overlapFiles, List<Worker> lookup) {

	public static final String CARD_SCOPE = "CARD_SCOPE";

	public record Card(int number, String title) {
	}

	public record Entry(String memberId, String memberName, String kind) {
	}

	/** 경로 검색 결과의 작업 하나. {@code planned}이면 카드 예정 범위로만 걸린 것이다. */
	public record Worker(String memberId, String memberName, String kind, String agent, Card card, boolean planned,
			Instant lastActiveAt) {
	}

	public static WorkingNow parse(String json) {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		List<Entry> entries = new ArrayList<>();
		for (JsonElement e : array(root, "entries")) {
			JsonObject o = e.getAsJsonObject();
			entries.add(new Entry(str(o, "memberId"), str(o, "memberName"), str(o, "kind")));
		}
		int overlap = 0;
		for (JsonElement f : array(root, "files")) {
			JsonElement v = f.getAsJsonObject().get("overlap");
			if (v != null && v.isJsonPrimitive() && v.getAsBoolean()) {
				overlap++;
			}
		}
		List<Worker> workers = new ArrayList<>();
		JsonElement lookup = root.get("lookup");
		if (lookup != null && lookup.isJsonObject()) {
			for (JsonElement w : array(lookup.getAsJsonObject(), "workers")) {
				JsonObject o = w.getAsJsonObject();
				JsonElement card = o.get("card");
				Card c = card != null && card.isJsonObject()
						? new Card(card.getAsJsonObject().get("number").getAsInt(), str(card.getAsJsonObject(), "title"))
						: null;
				String at = str(o, "lastActiveAt");
				JsonElement planned = o.get("planned");
				workers.add(new Worker(str(o, "memberId"), str(o, "memberName"), str(o, "kind"), str(o, "agent"), c,
						planned != null && planned.isJsonPrimitive() && planned.getAsBoolean(),
						at == null ? null : Instant.parse(at)));
			}
		}
		return new WorkingNow(List.copyOf(entries), overlap, List.copyOf(workers));
	}

	private static JsonArray array(JsonObject o, String name) {
		JsonElement e = o.get(name);
		return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
	}

	private static String str(JsonObject o, String name) {
		JsonElement e = o.get(name);
		return e == null || e.isJsonNull() ? null : e.getAsString();
	}

}
