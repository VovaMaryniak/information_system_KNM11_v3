package ua.knm.netpulse.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ua.knm.netpulse.domain.Probe;

/** Зонди RIPE Atlas. */
public interface ProbeRepository extends JpaRepository<Probe, Long> {
}
