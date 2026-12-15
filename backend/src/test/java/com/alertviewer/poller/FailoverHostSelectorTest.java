package com.alertviewer.poller;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FailoverHostSelectorTest {

    @Test
    void returnsOriginalOrderBeforeAnySuccess() {
        var selector = new FailoverHostSelector();
        List<String> pool = List.of("http://vm-1:9093", "http://vm-2:9093", "http://vm-3:9093");

        assertThat(selector.orderedHosts(pool))
                .containsExactly("http://vm-1:9093", "http://vm-2:9093", "http://vm-3:9093");
    }

    @Test
    void sticksToLastSuccessfulHostAndWrapsAround() {
        var selector = new FailoverHostSelector();
        List<String> pool = List.of("http://vm-1:9093", "http://vm-2:9093", "http://vm-3:9093");

        selector.markSuccess(pool, "http://vm-2:9093");

        assertThat(selector.orderedHosts(pool))
                .containsExactly("http://vm-2:9093", "http://vm-3:9093", "http://vm-1:9093");

        selector.markSuccess(pool, "http://vm-3:9093");

        assertThat(selector.orderedHosts(pool))
                .containsExactly("http://vm-3:9093", "http://vm-1:9093", "http://vm-2:9093");
    }

    @Test
    void sharesStickyStateAcrossEqualPoolsAndIsolatesDifferentPools() {
        var selector = new FailoverHostSelector();
        List<String> poolA = List.of("http://vm-1:9093", "http://vm-2:9093");
        List<String> poolASame = List.of("http://vm-1:9093", "http://vm-2:9093");
        List<String> poolB = List.of("http://other-1:9093", "http://other-2:9093");

        selector.markSuccess(poolA, "http://vm-2:9093");

        assertThat(selector.orderedHosts(poolASame))
                .containsExactly("http://vm-2:9093", "http://vm-1:9093");
        assertThat(selector.orderedHosts(poolB))
                .containsExactly("http://other-1:9093", "http://other-2:9093");
    }
}
