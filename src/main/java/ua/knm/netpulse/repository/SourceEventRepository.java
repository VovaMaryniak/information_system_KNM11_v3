package ua.knm.netpulse.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.domain.SourceEvent;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Події окремих джерел. */
public interface SourceEventRepository extends JpaRepository<SourceEvent, Long> {

    @Query("select e from SourceEvent e where e.detector = :detector and e.end >= :from and e.start <= :to order by e.start")
    List<SourceEvent> findOverlapping(@Param("detector") String detector, @Param("from") Instant from, @Param("to") Instant to);

    @Query("select e from SourceEvent e where e.detector in :detectors and e.end >= :from and e.start <= :to order by e.start")
    List<SourceEvent> findOverlappingAny(@Param("detectors") List<String> detectors, @Param("from") Instant from, @Param("to") Instant to);

    @Modifying
    @Query("delete from SourceEvent e where e.detector = :detector and e.end >= :from")
    int deleteByDetectorEndingFrom(@Param("detector") String detector, @Param("from") Instant from);

    Optional<SourceEvent> findBySourceAndEntityKeyAndSignalAndDetectorAndStart(Source source, String entityKey, String signal,
                                                                                String detector, Instant start);

    long countByDetector(String detector);
}
