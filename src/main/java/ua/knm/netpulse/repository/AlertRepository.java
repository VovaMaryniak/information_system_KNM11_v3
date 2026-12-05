package ua.knm.netpulse.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ua.knm.netpulse.domain.Alert;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Сповіщення. */
public interface AlertRepository extends JpaRepository<Alert, Long> {
    Optional<Alert> findByEventKey(String eventKey);

    List<Alert> findByCreatedAtAfterOrderByCreatedAtDesc(Instant after);

    List<Alert> findTop100ByOrderByEventStartDesc();
}
