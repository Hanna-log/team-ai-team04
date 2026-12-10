package dev.teamai.session.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SessionSummaryEditRepository extends JpaRepository<SessionSummaryEdit, UUID> {

	List<SessionSummaryEdit> findBySessionPkOrderByEditedAtDesc(UUID sessionPk);

}
