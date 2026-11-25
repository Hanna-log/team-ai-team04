package com.example.jpa.architecture;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

/** team-ai가 만든 쿼리 수 도우미예요. Hibernate Statistics로 실행된 SQL 수를 세요(새 라이브러리 없음). */
public final class QueryCounter {

	private final Statistics statistics;

	public QueryCounter(EntityManagerFactory entityManagerFactory) {
		this.statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		this.statistics.setStatisticsEnabled(true);
	}

	/** action을 돌리는 동안 실행된 SQL 수. */
	public long count(Runnable action) {
		statistics.clear();
		action.run();
		return statistics.getPrepareStatementCount();
	}

	/** 쿼리 수가 상한을 넘으면 "N+1 의심: 쿼리 21번(상한 3번) — 대상"으로 실패해요. */
	public void assertAtMost(int limit, String what, Runnable action) {
		long queries = count(action);
		if (queries > limit) {
			throw new AssertionError("N+1 의심: 쿼리 " + queries + "번(상한 " + limit + "번) — " + what);
		}
	}

}
