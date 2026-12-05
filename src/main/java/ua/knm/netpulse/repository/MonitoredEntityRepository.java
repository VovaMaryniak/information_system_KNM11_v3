package ua.knm.netpulse.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ua.knm.netpulse.domain.EntityType;
import ua.knm.netpulse.domain.MonitoredEntity;

import java.util.List;

/** Довідник об'єктів моніторингу. */
public interface MonitoredEntityRepository extends JpaRepository<MonitoredEntity, String> {
    List<MonitoredEntity> findByTypeOrderByKey(EntityType type);
}
