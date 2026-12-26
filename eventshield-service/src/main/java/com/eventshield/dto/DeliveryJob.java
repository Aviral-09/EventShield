package com.eventshield.dto;

import java.util.UUID;

/** A job claimed by a worker, including its ownership token. */
public record DeliveryJob(
        UUID id,
        UUID token,
        UUID eventId,
        String target,
        String keyRef,
        String body,
        int attempt,
        int cycle) {}
