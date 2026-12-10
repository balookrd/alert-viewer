package com.alertviewer.repository;

import com.alertviewer.domain.AlertRecord;

import java.util.List;

public record AlertPage(
        List<AlertRecord> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
