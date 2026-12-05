package ua.knm.netpulse.normalizer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.EntityType;
import ua.knm.netpulse.domain.MonitoredEntity;
import ua.knm.netpulse.repository.MonitoredEntityRepository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Реєстр об'єктів моніторингу: створює ієрархію «країна → області, провайдери»,
 * зберігає відповідність кодів IODA канонічним ключам і кешує довідник у памʼяті.
 */
@Service
public class EntityRegistry {

    private static final Logger log = LoggerFactory.getLogger(EntityRegistry.class);

    private final MonitoredEntityRepository repo;
    private final RegionDirectory regions;
    private final ProviderDirectory providers;
    private final NetPulseProperties props;
    private final Map<String, MonitoredEntity> cache = new ConcurrentHashMap<>();

    public EntityRegistry(MonitoredEntityRepository repo, RegionDirectory regions, ProviderDirectory providers,
                          NetPulseProperties props) {
        this.repo = repo;
        this.regions = regions;
        this.providers = providers;
        this.props = props;
    }

    /** Створює відсутні сутності (ідемпотентно). */
    @Transactional
    public void ensureEntities() {
        String c = props.getCountry();
        upsert(new MonitoredEntity(c, EntityType.COUNTRY, "Україна", "Ukraine", null), null, null, true);
        for (RegionDirectory.Region r : regions.regions()) {
            upsert(new MonitoredEntity(r.iso(), EntityType.REGION, r.nameUk(), r.nameEn(), c),
                    r.centroid().getY(), r.centroid().getX(), true);
        }
        for (int asn : providers.asns()) {
            upsert(new MonitoredEntity(ProviderDirectory.key(asn), EntityType.ASN, providers.displayName(asn), null, c),
                    null, null, providers.isMajor(asn));
        }
        repo.findAll().forEach(e -> cache.put(e.getKey(), e));
        log.info("Entity registry: {} entities", cache.size());
    }

    private void upsert(MonitoredEntity fresh, Double lat, Double lon, boolean major) {
        MonitoredEntity e = repo.findById(fresh.getKey()).orElse(fresh);
        if (e != fresh) {
            e.setNameUk(fresh.getNameUk());
            if (fresh.getNameEn() != null) {
                e.setNameEn(fresh.getNameEn());
            }
        }
        if (lat != null) {
            e.setCentroid(lat, lon);
        }
        e.setMajor(major);
        repo.save(e);
    }

    /**
     * Запамʼятовує код IODA для сутності.
     *
     * @param key      канонічний ключ
     * @param iodaCode код IODA (напр. 4377 для UA-30)
     */
    @Transactional
    public void setIodaCode(String key, String iodaCode) {
        repo.findById(key).ifPresent(e -> {
            if (!iodaCode.equals(e.getIodaCode())) {
                e.setIodaCode(iodaCode);
                repo.save(e);
            }
            cache.put(key, e);
        });
    }

    /**
     * Оновлює англомовну назву провайдера з RIPEstat.
     *
     * @param asn    номер
     * @param holder офіційна назва
     */
    @Transactional
    public void setHolder(int asn, String holder) {
        providers.registerHolder(asn, holder);
        repo.findById(ProviderDirectory.key(asn)).ifPresent(e -> {
            e.setNameEn(holder);
            repo.save(e);
            cache.put(e.getKey(), e);
        });
    }

    /** @return сутність за ключем */
    public Optional<MonitoredEntity> get(String key) {
        if (cache.isEmpty()) {
            repo.findAll().forEach(e -> cache.put(e.getKey(), e));
        }
        return Optional.ofNullable(cache.get(key));
    }

    /** @return назва для відображення */
    public String displayName(String key) {
        return get(key).map(MonitoredEntity::getNameUk).orElse(key);
    }

    /** @return усі сутності заданого типу */
    public List<MonitoredEntity> byType(EntityType type) {
        return repo.findByTypeOrderByKey(type);
    }

    /** @return усі сутності */
    public List<MonitoredEntity> all() {
        return repo.findAll();
    }

    /**
     * Чи пов'язані дві сутності в ієрархії (однакові або батько/нащадок).
     *
     * @return true, якщо пов'язані
     */
    public boolean related(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        String pa = get(a).map(MonitoredEntity::getParentKey).orElse(null);
        String pb = get(b).map(MonitoredEntity::getParentKey).orElse(null);
        return b.equals(pa) || a.equals(pb);
    }
}
