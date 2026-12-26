package com.eventshield.dto;

import java.util.UUID;

public record ExistingEvent(UUID id, String payloadHash, int routeCount) {}
