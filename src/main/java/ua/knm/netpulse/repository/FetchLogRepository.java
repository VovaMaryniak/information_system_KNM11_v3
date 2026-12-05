package ua.knm.netpulse.repository;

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
}
