package com.alertviewer.api;

import com.alertviewer.poller.AlertPollerService;
import com.alertviewer.poller.SourceStatus;
import com.alertviewer.poller.SourceStatusRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/sources")
public class SourceController {

    private final SourceStatusRegistry statusRegistry;
    private final AlertPollerService pollerService;

    public SourceController(SourceStatusRegistry statusRegistry, AlertPollerService pollerService) {
        this.statusRegistry = statusRegistry;
        this.pollerService = pollerService;
    }

    @GetMapping
    public List<SourceStatus> list() {
        return statusRegistry.getAll();
    }

    @PostMapping("/{id}/sync")
    public SourceStatus sync(@PathVariable String id) {
        return pollerService.syncSource(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Source not found: " + id));
    }
}
