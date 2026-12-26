package com.eventshield.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ProducerRepository {
    private final JdbcTemplate db;

    public ProducerRepository(JdbcTemplate db) {
        this.db = db;
    }

    public List<UUID> findEnabledByKeyHash(String hash) {
        return db.query(
                "SELECT id FROM producers WHERE api_key_hash=? AND enabled",
                (rs, row) -> rs.getObject(1, UUID.class),
                hash);
    }

    public void seedProducer(UUID id, String name, String hash) {
        db.update(
                "INSERT INTO producers(id,name,api_key_hash) VALUES(?,?,?) ON CONFLICT(id) DO UPDATE SET api_key_hash=excluded.api_key_hash",
                id,
                name,
                hash);
    }

    public void seedDestination(UUID id, UUID producer, String name, String url) {
        db.update(
                "INSERT INTO destinations(id,producer_id,name,url) VALUES(?,?,?,?) ON CONFLICT(id) DO NOTHING",
                id,
                producer,
                name,
                url);
    }

    public void createProducer(UUID id, String name, String hash) {
        db.update("INSERT INTO producers(id,name,api_key_hash) VALUES(?,?,?)", id, name, hash);
    }

    public void updateKey(UUID id, String hash) {
        db.update("UPDATE producers SET api_key_hash=? WHERE id=?", hash, id);
    }

    public void setEnabled(UUID id, boolean enabled) {
        db.update("UPDATE producers SET enabled=? WHERE id=?", enabled, id);
    }
}
