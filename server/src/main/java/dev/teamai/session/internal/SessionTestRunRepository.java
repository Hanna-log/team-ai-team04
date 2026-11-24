package dev.teamai.session.internal;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SessionTestRunRepository extends JpaRepository<SessionTestRun, UUID> {

}
