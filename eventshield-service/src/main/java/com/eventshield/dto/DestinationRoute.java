package com.eventshield.dto;

import java.util.UUID;

public record DestinationRoute(UUID id, String url, String signingKeyRef) {}
