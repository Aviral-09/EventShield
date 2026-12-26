package com.eventshield.dto;

import java.time.Instant;

/** The producer key is provided only when first created. */
public record AuthGrant(WorkspaceProfile profile, String token, Instant expiresAt, String producerKey) {}
