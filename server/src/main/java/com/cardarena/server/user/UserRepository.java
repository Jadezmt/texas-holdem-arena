package com.cardarena.server.user;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Long> {

  Optional<User> findByUsernameIgnoreCase(String username);

  boolean existsByUsernameIgnoreCase(String username);

  /** Players who have finished at least one match, best rating first. */
  @Query("select u from User u where u.gamesPlayed > 0 order by u.rating desc, u.id asc")
  List<User> findRanked(Pageable pageable);
}
