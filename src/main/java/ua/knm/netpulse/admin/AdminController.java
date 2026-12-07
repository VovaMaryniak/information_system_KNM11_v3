package ua.knm.netpulse.admin;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Службові дії: резервні копії бази даних.
 */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin", description = "Резервні копії БД")
public class AdminController {

    private final BackupService backups;

    public AdminController(BackupService backups) {
        this.backups = backups;
    }

    @GetMapping("/backups")
    @Operation(summary = "Список резервних копій (від найновішої)")
    public Map<String, Object> list() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("supported", backups.supported());
        m.put("dir", backups.dir().toString());
        m.put("files", backups.supported() ? backups.list() : List.of());
        return m;
    }

    @PostMapping("/backup")
    @Operation(summary = "Зробити резервну копію зараз (H2)")
    public ResponseEntity<BackupService.BackupFile> backup() {
        return ResponseEntity.status(HttpStatus.CREATED).body(backups.create());
    }

    @GetMapping("/backups/{name}")
    @Operation(summary = "Завантажити резервну копію")
    public ResponseEntity<Resource> download(@PathVariable String name) {
        var path = backups.find(name).orElseThrow(() -> new NoSuchElementException("Backup not found: " + name));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .body(new FileSystemResource(path));
    }

    @ExceptionHandler(UnsupportedOperationException.class)
    public ProblemDetail unsupported(UnsupportedOperationException e) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_IMPLEMENTED, e.getMessage());
        pd.setTitle("Not supported");
        return pd;
    }
}
