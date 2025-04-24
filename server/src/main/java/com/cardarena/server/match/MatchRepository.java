package com.cardarena.server.match;

import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MatchRepository extends JpaRepository<Match, Long> {

  /** Loads a match and its participants in one query. */
  @EntityGraph(attributePaths = "participants")
  Optional<Match> findWithParticipantsById(Long id);
}
