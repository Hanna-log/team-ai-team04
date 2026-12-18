package dev.teamai.board.internal;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 카드 하나와 그 카드에만 딸린 기록(댓글, 활동, PR 리뷰, 겹침)을 지운다. 다른 카드에서 이 카드를 가리키던 칸은 비운다. */
@Component
public class CardDeletion {

	private final JdbcClient sql;

	CardDeletion(JdbcClient sql) {
		this.sql = sql;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void delete(UUID teamId, UUID cardId) {
		update("delete from card_comment where team_id = :team and card_id = :card", teamId, cardId);
		update("delete from pr_review_comment where team_id = :team and card_id = :card", teamId, cardId);
		update("delete from pr_review where team_id = :team and card_id = :card", teamId, cardId);
		update("delete from card_activity where team_id = :team and card_id = :card", teamId, cardId);
		update("update card_activity set with_card_id = null where team_id = :team and with_card_id = :card", teamId, cardId);
		update("delete from card_overlap where team_id = :team and target_card_id = :card", teamId, cardId);
		update("update card_overlap set source_card_id = null where team_id = :team and source_card_id = :card", teamId,
				cardId);
		update("delete from work_card where team_id = :team and id = :card", teamId, cardId);
	}

	/** 카드에 AI 세션·직접 작업, 댓글, PR 리뷰 중 하나라도 붙어 있는지. */
	public boolean hasRecords(UUID teamId, UUID cardId) {
		return sql.sql("""
				select exists (select 1 from agent_session where team_id = :team and card_id = :card)
				    or exists (select 1 from card_comment where team_id = :team and card_id = :card)
				    or exists (select 1 from pr_review where team_id = :team and card_id = :card)""")
			.param("team", teamId)
			.param("card", cardId)
			.query(Boolean.class)
			.single();
	}

	private void update(String statement, UUID teamId, UUID cardId) {
		sql.sql(statement).param("team", teamId).param("card", cardId).update();
	}

}
