package ua.knm.netpulse.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ua.knm.netpulse.analytics.OverviewService;

/**
 * Зведення поточного стану для головної сторінки.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Overview", description = "Поточний стан зв’язку зрозумілою мовою")
public class OverviewController {

    private final OverviewService overview;

    public OverviewController(OverviewService overview) {
        this.overview = overview;
    }

    @GetMapping("/overview")
    @Operation(summary = "Що зараз: речення-підсумок, стан України, активні збої (від найсерйозніших), "
            + "найстабільніший і найпроблемніший провайдер за тиждень, час оновлення, недоступні джерела")
    public OverviewService.Overview overview() {
        return overview.overview();
    }
}
