package ua.knm.netpulse.fusion;

import ua.knm.netpulse.domain.Source;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Кластер подій різних джерел, що описують один збій однієї сутності.
 *
 * @param entityKey сутність
 * @param members   події-учасники
 */
public record FusedEvent(String entityKey, List<EventView> members) {

    /** @return найраніший початок */
    public Instant start() {
        return members.stream().map(EventView::start).min(Comparator.naturalOrder()).orElseThrow();
    }

    /** @return найпізніший кінець */
    public Instant end() {
        return members.stream().map(EventView::end).max(Comparator.naturalOrder()).orElseThrow();
    }

    /** @return незалежні джерела, що підтверджують подію */
    public Set<Source> sources() {
        return members.stream().map(EventView::source).collect(Collectors.toCollection(TreeSet::new));
    }

    /** @return сигнали, що підтверджують подію */
    public Set<String> signals() {
        return members.stream().map(EventView::signal).collect(Collectors.toCollection(TreeSet::new));
    }

    /** @return максимальна глибина падіння */
    public double depth() {
        return members.stream().mapToDouble(EventView::depth).max().orElse(0);
    }

    /** @return максимальна кількість відключених зондів */
    public int probesOffline() {
        return members.stream().mapToInt(EventView::probesOffline).max().orElse(0);
    }

    /** @return джерело, що побачило збій першим */
    public Source firstSource() {
        return members.stream().min(Comparator.comparing(EventView::start)).map(EventView::source).orElseThrow();
    }

    /** @return тривалість */
    public Duration duration() {
        return Duration.between(start(), end());
    }
}
