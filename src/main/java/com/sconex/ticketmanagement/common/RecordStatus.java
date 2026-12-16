package com.sconex.ticketmanagement.common;

/** Lifecycle of Phase 2 records. Records are deactivated, never hard-deleted, so history stays intact. */
public enum RecordStatus {
    ACTIVE, INACTIVE
}
