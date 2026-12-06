package ua.knm.netpulse.repository;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import ua.knm.netpulse.domain.FetchLog;

import java.util.List;
import java.util.Optional;

/** Журнал запусків збору. */
public interface FetchLogRepository extends JpaRepository<FetchLog, Long> {
    List<FetchLog> findAllByOrderByStartedAtDesc(Pageable pageable);

    Optional<FetchLog> findFirstByCollectorAndStatusOrderByStartedAtDesc(String collector, String status);

    Optional<FetchLog> findFirstByCollectorOrderByStartedAtDesc(String collector);

    boolean existsByCollectorAndModeAndStatus(String collector, String mode, String status);

    Optional<FetchLog> findFirstByCollectorAndModeOrderByStartedAtDesc(String collector, String mode);

    /**
     * Позначає як FAILED записи, що залишилися в стані RUNNING після аварійної зупинки.
     *
     * @return кількість оновлених записів
     */
    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("update FetchLog f set f.status = 'FAILED', f.finishedAt = :now, "
            + "f.message = 'interrupted: application stopped before completion' where f.status = 'RUNNING'")
    int failInterrupted(@Param("now") Instant now);
}
