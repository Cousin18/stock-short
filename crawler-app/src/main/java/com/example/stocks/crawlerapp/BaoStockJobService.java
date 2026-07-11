package com.example.stocks.crawlerapp;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.scheduler.Schedulers;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Service
public final class BaoStockJobService {
    private static final System.Logger LOG = System.getLogger(BaoStockJobService.class.getName());
    private final String python;
    private final String script;
    private final Path workingDirectory;
    private volatile JobStatus status = new JobStatus("IDLE", null, null, null, null);

    BaoStockJobService(@Value("${crawler.baostock.python-executable:.venv/Scripts/python.exe}") String python,
                       @Value("${crawler.baostock.script:tools/baostock_bootstrap.py}") String script,
                       @Value("${crawler.baostock.working-directory:.}") String workingDirectory) {
        this.python = python;
        this.script = script;
        this.workingDirectory = Path.of(workingDirectory).toAbsolutePath().normalize();
    }

    synchronized JobStatus start(LocalDate start, LocalDate end) {
        if (start.isAfter(end)) throw new IllegalArgumentException("startDate must not be after endDate");
        if ("RUNNING".equals(status.state())) return status;
        status = new JobStatus("RUNNING", start, end, Instant.now(), null);
        Schedulers.boundedElastic().schedule(() -> run(start, end));
        return status;
    }

    JobStatus status() { return status; }

    List<String> command(LocalDate start, LocalDate end) {
        return List.of(python, script, "--start", start.toString(), "--end", end.toString());
    }

    private void run(LocalDate start, LocalDate end) {
        try {
            var process = new ProcessBuilder(command(start, end)).directory(workingDirectory.toFile())
                    .redirectErrorStream(true).start();
            try (var output = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                output.lines().forEach(line -> LOG.log(System.Logger.Level.INFO, "BaoStock {0}", line));
            }
            var exitCode = process.waitFor();
            status = new JobStatus(exitCode == 0 ? "COMPLETED" : "FAILED", start, end,
                    status.startedAt(), exitCode == 0 ? null : "process exited with code " + exitCode);
        } catch (Exception error) {
            LOG.log(System.Logger.Level.ERROR, "BaoStock任务失败", error);
            status = new JobStatus("FAILED", start, end, status.startedAt(), error.getMessage());
        }
    }

    record JobStatus(String state, LocalDate startDate, LocalDate endDate, Instant startedAt, String message) {}
}
