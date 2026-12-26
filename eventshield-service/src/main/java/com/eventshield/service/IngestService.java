package com.eventshield.service;

import com.eventshield.repository.EventRepository;
import com.eventshield.util.Crypto;
import com.eventshield.dto.IngestResult;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.time.Instant;
import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import io.micrometer.core.instrument.MeterRegistry;

@Service
public class IngestService {
    private final EventRepository events;
    final ObjectMapper mapper;
    final MeterRegistry metrics;

    public IngestService(EventRepository events, ObjectMapper mapper, MeterRegistry metrics) {
        this.events = events;
        this.mapper = mapper;
        this.metrics = metrics;
    }

    @Transactional
    public IngestResult accept(UUID producer, String raw) throws Exception {
        JsonNode root =
                mapper.reader()
                        .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                        .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                        .readTree(raw);
        if (root == null
                || !root.isObject()
                || !root.path("eventId").isTextual()
                || !root.path("type").isTextual()
                || !root.path("occurredAt").isTextual()
                || !root.path("data").isObject())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid event envelope");
        String id = root.path("eventId").asText(), type = root.path("type").asText();
        if (!id.matches("[A-Za-z0-9._:-]{1,128}") || !type.matches("[A-Za-z0-9._:-]{1,128}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid identifiers");
        try {
            Instant.parse(root.path("occurredAt").asText());
        } catch (Exception e) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "occurredAt must be ISO-8601");
        }
        String canonical = mapper.writeValueAsString(sort(root));
        String hash = Crypto.hash(canonical);
        UUID event = UUID.randomUUID();
        var routes = events.findRoutes(producer, type);
        int inserted =
                events.insertEvent(event, producer, id, type, canonical, hash, routes.size());
        if (inserted == 0) {
            var prev = events.findExisting(producer, id);
            if (!hash.equals(prev.payloadHash()))
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT, "Event ID already used with different content");
            metrics.counter("shield.duplicates").increment();
            return new IngestResult(prev.id(), id, prev.routeCount(), true);
        }
        for (var route : routes) events.insertDelivery(event, route);
        org.springframework.transaction.support.TransactionSynchronizationManager
                .registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() {
                            public void afterCommit() {
                                metrics.counter("shield.accepted").increment();
                            }
                        });
        return new IngestResult(event, id, routes.size(), false);
    }

    private JsonNode sort(JsonNode n) {
        if (n.isObject()) {
            ObjectNode result = mapper.createObjectNode();
            TreeMap<String, JsonNode> sorted = new TreeMap<>();
            n.fields().forEachRemaining(e -> sorted.put(e.getKey(), e.getValue()));
            sorted.forEach((k, v) -> result.set(k, sort(v)));
            return result;
        }
        if (n.isArray()) {
            ArrayNode a = mapper.createArrayNode();
            n.forEach(v -> a.add(sort(v)));
            return a;
        }
        return n;
    }
}
