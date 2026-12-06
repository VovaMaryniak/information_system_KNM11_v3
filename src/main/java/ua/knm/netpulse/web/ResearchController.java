package ua.knm.netpulse.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ua.knm.netpulse.config.NetPulseProperties;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Результати експериментів для сторінки «Для дослідника»: таблиця {@code summary.csv}
 * і перелік графіків із каталогу результатів (лише читання, лише файли з безпечними іменами).
 */
@RestController
@RequestMapping("/api/research")
@Tag(name = "Research", description = "Результати експериментів (каталог results/)")
public class ResearchController {

    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9_\\-]+\\.(png|csv|md)");

    private final NetPulseProperties props;

    public ResearchController(NetPulseProperties props) {
        this.props = props;
    }

    private Path dir() {
        return Path.of(props.getUi().getResultsDir());
    }

    @GetMapping("/experiments")
    @Operation(summary = "Зведена таблиця експериментів (summary.csv) і список файлів результатів")
    public Map<String, Object> experiments() throws IOException {
        Map<String, Object> out = new LinkedHashMap<>();
        Path summary = dir().resolve("summary.csv");
        out.put("available", Files.isRegularFile(summary));
        List<String> header = List.of();
        List<List<String>> rows = new ArrayList<>();
        if (Files.isRegularFile(summary)) {
            List<String> lines = Files.readAllLines(summary, StandardCharsets.UTF_8).stream()
                    .filter(l -> !l.isBlank()).toList();
            if (!lines.isEmpty()) {
                header = Arrays.asList(lines.get(0).split(",", -1));
                lines.stream().skip(1).forEach(l -> rows.add(Arrays.asList(l.split(",", -1))));
            }
        }
        out.put("header", header);
        out.put("rows", rows);
        List<String> files = new ArrayList<>();
        if (Files.isDirectory(dir())) {
            try (Stream<Path> s = Files.list(dir())) {
                s.map(p -> p.getFileName().toString()).filter(n -> SAFE_NAME.matcher(n).matches()).sorted().forEach(files::add);
            }
        }
        out.put("files", files);
        return out;
    }

    @GetMapping("/files/{name:.+}")
    @Operation(summary = "Файл результатів (PNG, CSV або MD)")
    public ResponseEntity<Resource> file(@PathVariable String name) {
        if (!SAFE_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Bad file name");
        }
        Path p = dir().resolve(name).normalize();
        if (!p.startsWith(dir().normalize()) || !Files.isRegularFile(p)) {
            throw new NoSuchElementException("No such result file: " + name);
        }
        MediaType type = name.endsWith(".png") ? MediaType.IMAGE_PNG
                : name.endsWith(".csv") ? MediaType.parseMediaType("text/csv;charset=UTF-8")
                : MediaType.parseMediaType("text/markdown;charset=UTF-8");
        return ResponseEntity.ok().contentType(type).body(new FileSystemResource(p));
    }
}
