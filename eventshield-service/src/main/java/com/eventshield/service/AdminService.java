package com.eventshield.service;

import com.eventshield.config.ShieldConfig;
import com.eventshield.repository.AdminRepository;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AdminService {
    private final AdminRepository repository;
    private final ShieldConfig config;
    private final AccountService accounts;

    public AdminService(AdminRepository repository, ShieldConfig config, AccountService accounts) {
        this.repository = repository;
        this.config = config;
        this.accounts = accounts;
    }

    public Map<String, Object> events(
            String actor, String status, String type, int page, int size) {
        if (page < 0 || page > 100000 || size < 1 || size > 100) throw bad("Invalid page or size");
        if (!Set.of("", "PENDING", "IN_FLIGHT", "RETRY_WAIT", "DELIVERED", "DEAD", "NO_ROUTE")
                .contains(status)) throw bad("Invalid status");
        return Map.of(
                "items",
                repository.events(owner(actor), status, type, page, size),
                "page",
                page,
                "size",
                size);
    }

    public Map<String, Object> event(String actor, UUID id) {
        var rows = repository.event(owner(actor), id);
        if (rows.isEmpty()) throw missing();
        return Map.of("event", rows.getFirst(), "deliveries", repository.deliveries(id));
    }

    public List<Map<String, Object>> attempts(String actor, UUID id) {
        verifyDelivery(actor, id);
        return repository.attempts(id);
    }

    @Transactional
    public Map<String, Object> replay(String actor, UUID id, String reason) {
        verifyDelivery(actor, id);
        if (reason == null || reason.isBlank() || reason.length() > 500)
            throw bad("Reason required (max 500 chars)");
        if (repository.replay(id) == 0)
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Only DEAD deliveries may be replayed");
        repository.audit(actor, "REPLAY", id, reason);
        return Map.of("id", id, "status", "PENDING");
    }

    public List<Map<String, Object>> destinations(String actor) {
        return repository.destinations(owner(actor));
    }

    @Transactional
    public Map<String, Object> create(String actor, String url, String name, String filter) {
        if (!config.receiverUrl().equals(url)
                || name == null
                || name.isBlank()
                || name.length() > 100
                || filter == null
                || !(filter.equals("*") || filter.matches("[A-Za-z0-9._:-]{1,128}")))
            throw bad("Use configured demo receiver URL, name, and valid filter");
        UUID id = UUID.randomUUID();
        repository.createDestination(id, owner(actor), name, url, filter);
        repository.audit(actor, "DESTINATION_CREATE", id, null);
        return Map.of("id", id);
    }

    @Transactional
    public Map<String, Object> edit(String actor, UUID id, Object value) {
        if (!(value instanceof Boolean enabled)) throw bad("enabled boolean required");
        if (repository.updateDestination(id, owner(actor), enabled) == 0) throw missing();
        repository.audit(actor, "DESTINATION_UPDATE", id, null);
        return Map.of("id", id, "enabled", enabled);
    }

    public Map<String, Object> summary(String actor) {
        return repository.summary(owner(actor));
    }

    private UUID owner(String actor) {
        return accounts.workspaceId(actor);
    }

    private void verifyDelivery(String actor, UUID id) {
        if (!repository.ownsDelivery(owner(actor), id)) throw missing();
    }

    private ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found");
    }

    private ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
