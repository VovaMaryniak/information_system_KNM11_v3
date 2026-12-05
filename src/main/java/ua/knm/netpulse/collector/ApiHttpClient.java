package ua.knm.netpulse.collector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;
import org.springframework.retry.policy.SimpleRetryPolicy;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import ua.knm.netpulse.config.NetPulseProperties;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Тонка обгортка над {@link RestClient} для відкритих API: таймаути, повторні спроби
 * з експоненційною затримкою (Spring Retry) для 5xx/429/мережевих помилок і мінімальний
 * інтервал між запитами для дотримання rate limit. Ключі та токени не використовуються.
 */
public class ApiHttpClient {

    private static final Logger log = LoggerFactory.getLogger(ApiHttpClient.class);

    private final String name;
    private final RestClient client;
    private final RetryTemplate retry;
    private final ObjectMapper mapper;
    private final long minIntervalMs;
    private final AtomicInteger requestCount = new AtomicInteger();
    private long lastRequestAt;

    /**
     * @param name   назва джерела (для журналу)
     * @param cfg    налаштування HTTP
     * @param mapper Jackson
     */
    public ApiHttpClient(String name, NetPulseProperties.Http cfg, ObjectMapper mapper) {
        this.name = name;
        this.mapper = mapper;
        this.minIntervalMs = cfg.getMinInterval().toMillis();
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout((int) cfg.getConnectTimeout().toMillis());
        rf.setReadTimeout((int) cfg.getReadTimeout().toMillis());
        this.client = RestClient.builder()
                .baseUrl(cfg.getBaseUrl())
                .requestFactory(rf)
                .defaultHeader("User-Agent", "UA-NetPulse/1.0 (academic research; read-only)")
                .defaultHeader("Accept", "application/json")
                .build();
        this.retry = buildRetry(cfg);
    }

    private static RetryTemplate buildRetry(NetPulseProperties.Http cfg) {
        RetryTemplate t = new RetryTemplate();
        SimpleRetryPolicy policy = new SimpleRetryPolicy(cfg.getMaxAttempts(), Map.of(
                HttpServerErrorException.class, true,
                ResourceAccessException.class, true,
                TooManyRequestsException.class, true,
                HttpClientErrorException.class, false), true);
        t.setRetryPolicy(policy);
        ExponentialBackOffPolicy backOff = new ExponentialBackOffPolicy();
        backOff.setInitialInterval(Math.max(1, cfg.getBackoff().toMillis()));
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(60_000);
        t.setBackOffPolicy(backOff);
        return t;
    }

    /**
     * Виконує GET і повертає JSON-дерево.
     *
     * @param uri відносний URI з параметрами
     * @return корінь JSON
     */
    public JsonNode getJson(String uri) {
        String body = retry.execute(ctx -> {
            throttle();
            requestCount.incrementAndGet();
            if (ctx.getRetryCount() > 0) {
                log.warn("[{}] retry #{} for {}", name, ctx.getRetryCount(), uri);
            }
            return client.get().uri(uri)
                    .retrieve()
                    .onStatus(s -> s.value() == 429, (req, resp) -> {
                        throw new TooManyRequestsException(name + ": HTTP 429 for " + uri);
                    })
                    .onStatus(HttpStatusCode::is4xxClientError, (req, resp) -> {
                        throw new HttpClientErrorException(resp.getStatusCode(), name + ": client error for " + uri);
                    })
                    .body(String.class);
        });
        try {
            return mapper.readTree(body == null ? "null" : body);
        } catch (IOException e) {
            throw new CollectorException(name + ": invalid JSON from " + uri, e);
        }
    }

    private synchronized void throttle() {
        long now = System.currentTimeMillis();
        long wait = lastRequestAt + minIntervalMs - now;
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CollectorException(name + ": interrupted while throttling", e);
            }
        }
        lastRequestAt = System.currentTimeMillis();
    }

    /** @return кількість виконаних запитів і скидання лічильника */
    public int drainRequestCount() {
        return requestCount.getAndSet(0);
    }

    /** Помилка «занадто багато запитів» — підлягає повтору. */
    public static class TooManyRequestsException extends RuntimeException {
        public TooManyRequestsException(String message) {
            super(message);
        }
    }
}
