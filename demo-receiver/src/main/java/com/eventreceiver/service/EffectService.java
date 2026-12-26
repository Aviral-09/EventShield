package com.eventreceiver.service;

import com.eventreceiver.repository.EffectRepository;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class EffectService {
    private final EffectRepository db;

    public EffectService(EffectRepository db) {
        this.db = db;
    }

    @Transactional
    public boolean apply(UUID key, UUID event, String hash) {
        int n = db.insert(key, event, hash);
        if (n == 0) {
            var row = db.find(key);
            if (!event.equals(row.get("event_id")) || !hash.equals(row.get("payload_hash")))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Conflicting delivery");
        }
        return n == 1;
    }

    public long count() {
        return db.count();
    }

    public java.util.List<java.util.Map<String, Object>> recent() {
        return db.recent();
    }
}
