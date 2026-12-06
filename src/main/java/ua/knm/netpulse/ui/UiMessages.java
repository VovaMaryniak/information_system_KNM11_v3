package ua.knm.netpulse.ui;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Усі тексти інтерфейсу з {@code messages_uk.properties} як словник для JavaScript:
 * сторінки отримують його через модель Thymeleaf, тож скрипти не містять захардкоджених рядків.
 */
@Component
public class UiMessages {

    /** Файл текстів інтерфейсу. */
    public static final String BUNDLE = "messages_uk.properties";

    private final Map<String, String> all;

    public UiMessages() {
        try {
            Properties p = PropertiesLoaderUtils.loadProperties(
                    new EncodedResource(new ClassPathResource(BUNDLE), StandardCharsets.UTF_8));
            Map<String, String> m = new TreeMap<>();
            p.stringPropertyNames().forEach(k -> m.put(k, p.getProperty(k)));
            this.all = Collections.unmodifiableMap(m);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load " + BUNDLE, e);
        }
    }

    /** @return ключ → текст (шаблони з {0}, {1} підставляє клієнт) */
    public Map<String, String> all() {
        return all;
    }
}
