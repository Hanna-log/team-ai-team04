package dev.teamai.team.internal;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TeamRepository extends JpaRepository<Team, UUID> {

	Optional<Team> findByTeamKeyHash(String teamKeyHash);

	Optional<Team> findByIntegrationKeyHash(String integrationKeyHash);

}
