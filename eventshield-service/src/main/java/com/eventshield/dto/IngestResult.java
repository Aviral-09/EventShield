package com.eventshield.dto;

import java.util.UUID;

/** Response for a newly accepted or duplicate submission. */
public record IngestResult(UUID id, String externalEventId, int routeCount, boolean duplicate) {}
