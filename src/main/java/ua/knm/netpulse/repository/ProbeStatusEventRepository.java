package ua.knm.netpulse.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ua.knm.netpulse.domain.ProbeStatusEvent;

import java.time.Instant;
import java.util.List;

/** Історія підключень зондів. */
public interface ProbeStatusEventRepository extends JpaRepository<ProbeStatusEvent, Long> {
    List<ProbeStatusEvent> findByTsBetweenOrderByTs(Instant from, Instant to);

    List<ProbeStatusEvent> findByProbeIdOrderByTs(Long probeId);

    boolean existsByProbeIdAndTsAndOrigin(Long probeId, Instant ts, String origin);
}
