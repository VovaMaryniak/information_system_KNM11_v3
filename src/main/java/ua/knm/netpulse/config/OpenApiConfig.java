package ua.knm.netpulse.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Опис REST API для Swagger UI ({@code /swagger-ui.html}).
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI netPulseOpenApi() {
        return new OpenAPI().info(new Info()
                .title("UA-NetPulse API")
                .version("1.0")
                .description("Збір і аналіз даних про стан інтернет-зв'язку в Україні з відкритих джерел "
                        + "(IODA, RIPE Atlas, RIPEstat). Система лише читає публічні агреговані дані.")
                .license(new License().name("Дані: IODA © Georgia Tech; RIPE Atlas / RIPEstat © RIPE NCC")));
    }
}
