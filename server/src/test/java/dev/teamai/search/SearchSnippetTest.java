package dev.teamai.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** 검색 결과 미리 보기 조각을 어느 칸에서 낼지(여러 낱말 검색). */
class SearchSnippetTest {

	private static SearchQuery query(String q) {
		return SearchQuery.parse(q, null, null, null, null, null, null, null);
	}

	@Test
	void 여러_낱말이면_모든_낱말이_든_칸을_앞_칸보다_먼저_고른다() {
		List<SearchService.Field> fields = List.of(new SearchService.Field("headline", "예약 목록 화면 정리"),
				new SearchService.Field("done", "날짜 필터 추가"),
				new SearchService.Field("decisions", "중복 예약은 서버에서 막는다: 같은 방·시간이면 409"));

		SearchService.Snippet s = SearchService.snippet(fields, List.of(), query("중복 예약"));

		assertThat(s.field()).isEqualTo("decisions");
		assertThat(s.text()).contains("중복 예약은");
		assertThat(s.highlights()).hasSize(2);
	}

	@Test
	void 모든_낱말이_든_칸이_없을_때만_일부_낱말이_든_첫_칸을_쓴다() {
		List<SearchService.Field> fields = List.of(new SearchService.Field("headline", "결제 연동 시작"),
				new SearchService.Field("done", "예약 알림 메일"), new SearchService.Field("remaining", "중복 확인은 다음에"));

		SearchService.Snippet s = SearchService.snippet(fields, List.of(), query("중복 예약"));

		assertThat(s.field()).isEqualTo("done");
		assertThat(s.text()).isEqualTo("예약 알림 메일");
	}

	@Test
	void 모든_낱말이_든_파일_경로가_일부_낱말만_든_칸보다_먼저다() {
		List<SearchService.Field> fields = List.of(new SearchService.Field("headline", "Booking API 손보기"));

		SearchService.Snippet s = SearchService.snippet(fields,
				List.of("server/src/main/java/Booking.java", "server/src/main/java/BookingOverlapGuard.java"),
				query("booking overlap"));

		assertThat(s.field()).isEqualTo("file");
		assertThat(s.text()).isEqualTo("server/src/main/java/BookingOverlapGuard.java");
	}

	@Test
	void 낱말_하나면_전처럼_처음_든_칸을_고른다() {
		List<SearchService.Field> fields = List.of(new SearchService.Field("headline", "예약 목록"),
				new SearchService.Field("decisions", "중복 예약 막기"));

		assertThat(SearchService.snippet(fields, List.of(), query("예약")).field()).isEqualTo("headline");
	}

}
