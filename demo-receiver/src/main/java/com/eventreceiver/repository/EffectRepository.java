package com.eventreceiver.repository;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.jdbc.core.JdbcTemplate;

@Repository
public class EffectRepository {
    private final JdbcTemplate db;

    public EffectRepository(JdbcTemplate db) {
        this.db = db;
    }

    public int insert(UUID key, UUID event, String hash) {
        return db.update(
                "INSERT INTO receiver_effects(delivery_key,event_id,payload_hash) VALUES(?,?,?) ON CONFLICT(delivery_key) DO NOTHING",
                key,
                event,
                hash);
    }

    public Map<String, Object> find(UUID key) {
        return db.queryForMap(
                "SELECT event_id,payload_hash FROM receiver_effects WHERE delivery_key=?", key);
    }

    public long count() {
        return db.queryForObject("SELECT count(*) FROM receiver_effects", Long.class);
    }

    public List<Map<String, Object>> recent() {
        return db.queryForList(
                "SELECT delivery_key,event_id,applied_at FROM receiver_effects ORDER BY applied_at DESC LIMIT 100");
    }
}
