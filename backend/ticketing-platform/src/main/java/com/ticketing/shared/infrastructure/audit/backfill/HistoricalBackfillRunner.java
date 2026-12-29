package com.ticketing.shared.infrastructure.audit.backfill;

import com.ticketing.audit.contract.HistoricalImport;
import com.ticketing.shared.infrastructure.audit.JdbcAuditRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * One-shot operator entry point of the historical audit import (WP12-12). Inactive unless {@code audit.backfill.mode} is set, so a normal
 * start of the service never imports anything. Modes: {@code dry-run} (writes nothing, prints the manifest), {@code execute} (imports,
 * idempotent, resumable), {@code verify} (dry-run that fails the process when anything is still missing or conflicting). With
 * {@code audit.backfill.exit-after=true} (default) the process exits with 0 on success and 1 otherwise, so it can be a one-shot job.
 */
@Component
@ConditionalOnProperty(name = "audit.backfill.mode")
public class HistoricalBackfillRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(HistoricalBackfillRunner.class);

    private static final String[] SOURCES = {"checkin_records", "payment_dispositions", "checkin_devices"};

    private final JdbcTemplate jdbc;
    private final JdbcAuditRecorder recorder;
    private final ApplicationContext context;
    private final String mode;
    private final int batchSize;
    private final long limit;
    private final String manifestPath;
    private final boolean exitAfter;

    public HistoricalBackfillRunner(JdbcTemplate jdbc, JdbcAuditRecorder recorder, ApplicationContext context,
                                    @Value("${audit.backfill.mode}") String mode,
                                    @Value("${audit.backfill.batch-size:500}") int batchSize,
                                    @Value("${audit.backfill.limit:0}") long limit,
                                    @Value("${audit.backfill.manifest-path:}") String manifestPath,
                                    @Value("${audit.backfill.exit-after:true}") boolean exitAfter) {
        this.jdbc = jdbc;
        this.recorder = recorder;
        this.context = context;
        this.mode = mode;
        this.batchSize = batchSize;
        this.limit = limit;
        this.manifestPath = manifestPath;
        this.exitAfter = exitAfter;
    }

    @Override
    public void run(ApplicationArguments args) {
        int code = 0;
        try {
            code = execute();
        } catch (RuntimeException e) {
            log.error("historical audit import failed: {}", e.toString());
            code = 1;
        }
        if (exitAfter) {
            int exit = code;
            System.exit(SpringApplication.exit(context, () -> exit));
        }
    }

    int execute() {
        if (!mode.equals("dry-run") && !mode.equals("execute") && !mode.equals("verify")) {
            throw new IllegalArgumentException("audit.backfill.mode must be dry-run, execute or verify");
        }
        var backfill = new TicketingHistoricalBackfill(jdbc, recorder, batchSize, limit);
        HistoricalImport.Manifest manifest = backfill.run(!mode.equals("execute"));
        String json = manifest.toJson();
        if (!manifestPath.isBlank()) {
            try {
                Files.writeString(Path.of(manifestPath), json + "\n", StandardCharsets.UTF_8);
            } catch (java.io.IOException e) {
                throw new IllegalStateException("cannot write the manifest", e);
            }
        }
        if (mode.equals("verify")) {
            long open = 0;
            for (String src : SOURCES) {
                open += manifest.get(src, "WOULD_INSERT") + manifest.get(src, "CONFLICT");
            }
            return open == 0 ? 0 : 1;
        }
        long conflicts = 0;
        for (String src : SOURCES) {
            conflicts += manifest.get(src, "CONFLICT");
        }
        return conflicts == 0 ? 0 : 1;
    }
}
