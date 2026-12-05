package ua.knm.netpulse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import ua.knm.netpulse.experiments.ExperimentCli;

import java.util.Arrays;

/**
 * Точка входу UA-NetPulse.
 * <ul>
 *   <li>{@code java -jar app.jar} — вебзастосунок з планувальником збору;</li>
 *   <li>{@code java -jar app.jar experiment --detectors=all --fusion=all --snapshot=data/snapshot-YYYY-MM-DD}
 *       — відтворюваний запуск експериментів без вебсервера;</li>
 *   <li>{@code java -jar app.jar snapshot [--out=data/snapshot-YYYY-MM-DD]} — експорт даних з БД у знімок.</li>
 * </ul>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class NetPulseApplication {

    public static void main(String[] args) {
        if (args.length > 0 && "experiment".equals(args[0])) {
            System.exit(ExperimentCli.run(Arrays.copyOfRange(args, 1, args.length)));
        }
        if (args.length > 0 && "snapshot".equals(args[0])) {
            System.exit(ExperimentCli.exportSnapshot(Arrays.copyOfRange(args, 1, args.length)));
        }
        SpringApplication.run(NetPulseApplication.class, args);
    }
}
