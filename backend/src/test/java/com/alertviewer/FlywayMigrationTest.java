package com.alertviewer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "app.poller.initial-sync-on-startup=false",
        "app.poller.interval=PT1H"
})
@Testcontainers
class FlywayMigrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:19-alpine");

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void migrationCreatesAlertsTableAndIndexes() {
        List<String> indexes = jdbcTemplate.queryForList(
                "SELECT indexname FROM pg_indexes WHERE tablename = 'alerts'",
                String.class
        );

        assertThat(indexes).contains(
                "uq_alerts_source_fp_starts",
                "uq_alerts_open_source_fp",
                "idx_alerts_open",
                "idx_alerts_archive_starts_at",
                "idx_alerts_labels_gin",
                "idx_alerts_search_gin"
        );
    }
}
