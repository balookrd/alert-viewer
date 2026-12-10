package com.alertviewer.domain;

public enum AlertState {
    ACTIVE,
    SUPPRESSED,
    RESOLVED;

    public boolean isOpen() {
        return this == ACTIVE || this == SUPPRESSED;
    }
}
