package ua.knm.netpulse.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ua.knm.netpulse.domain.OutageEvent;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Узгоджені події відключення. */
public interface OutageEventRepository extends JpaRepository<OutageEvent, Long> {

    @Query("select o from OutageEvent o where o.detector = :detector and o.fusion = :fusion "
            + "and o.end >= :from and o.start <= :to and o.confidence >= :minConfidence order by o.start")
    List<OutageEvent> search(@Param("detector") String detector, @Param("fusion") String fusion,
                             @Param("from") Instant from, @Param("to") Instant to,
                             @Param("minConfidence") double minConfidence);

    @Query("select o from OutageEvent o where o.detector = :detector and o.fusion = :fusion and o.start >= :from")
    List<OutageEvent> findStartingFrom(@Param("detector") String detector, @Param("fusion") String fusion,
                                       @Param("from") Instant from);

    @EntityGraph(attributePaths = "contributions")
    Optional<OutageEvent> findWithContributionsById(Long id);

    @EntityGraph(attributePaths = "contributions")
    @Query("select distinct o from OutageEvent o where o.detector = :detector and o.fusion = :fusion "
            + "and o.end >= :from and o.start <= :to order by o.start")
    List<OutageEvent> searchWithContributions(@Param("detector") String detector, @Param("fusion") String fusion,
                                              @Param("from") Instant from, @Param("to") Instant to);

    Optional<OutageEvent> findByEventKey(String eventKey);
}
