package com.eventshield.repository;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AdminRepository {
    private final JdbcTemplate db;

    public AdminRepository(JdbcTemplate db) {
        this.db = db;
    }

    public List<Map<String, Object>> events(
            UUID producer, String status, String type, int page, int size) {
        String query =
                """
            SELECT e.id,e.external_event_id,e.event_type,e.received_at,e.route_count,
              CASE WHEN e.route_count=0 THEN 'NO_ROUTE'
                   WHEN count(d.id) FILTER(WHERE d.status='DEAD')>0 THEN 'DEAD'
                   WHEN count(d.id) FILTER(WHERE d.status='IN_FLIGHT')>0 THEN 'IN_FLIGHT'
                   WHEN count(d.id) FILTER(WHERE d.status='RETRY_WAIT')>0 THEN 'RETRY_WAIT'
                   WHEN count(d.id) FILTER(WHERE d.status='PENDING')>0 THEN 'PENDING'
                   ELSE 'DELIVERED' END AS status
              FROM events e LEFT JOIN deliveries d ON d.event_id=e.id
              WHERE e.producer_id=? AND (?='' OR e.event_type=?) GROUP BY e.id
            """;
        return db.queryForList(
                "SELECT * FROM ("
                        + query
                        + ") s WHERE (?='' OR status=?) ORDER BY received_at DESC,id DESC LIMIT ? OFFSET ?",
                producer,
                type,
                type,
                status,
                status,
                size,
                (long) page * size);
    }

    public List<Map<String, Object>> event(UUID producer, UUID id) {
        return db.queryForList(
                "SELECT id,external_event_id,event_type,received_at,route_count,payload::text AS payload FROM events WHERE id=? AND producer_id=?",
                id,
                producer);
    }

    public List<Map<String, Object>> deliveries(UUID event) {
        return db.queryForList(
                "SELECT id,status,attempts_total,attempts_in_cycle,replay_count,next_attempt_at,last_error,delivered_at,destination_id FROM deliveries WHERE event_id=? ORDER BY id",
                event);
    }

    public boolean ownsDelivery(UUID producer, UUID id) {
        return db.queryForObject(
                        "SELECT count(*) FROM deliveries d JOIN events e ON e.id=d.event_id WHERE d.id=? AND e.producer_id=?",
                        Long.class,
                        id,
                        producer)
                != 0;
    }

    public List<Map<String, Object>> attempts(UUID id) {
        return db.queryForList(
                "SELECT attempt_no,started_at,finished_at,outcome,http_status,latency_ms,error_code FROM delivery_attempts WHERE delivery_id=? ORDER BY attempt_no",
                id);
    }

    public int replay(UUID id) {
        return db.update(
                "UPDATE deliveries SET status='PENDING',attempts_in_cycle=0,replay_count=replay_count+1,next_attempt_at=now(),updated_at=now(),last_error=NULL WHERE id=? AND status='DEAD'",
                id);
    }

    public List<Map<String, Object>> destinations(UUID producer) {
        return db.queryForList(
                "SELECT id,name,url,event_type_filter,enabled,version FROM destinations WHERE producer_id=? ORDER BY name",
                producer);
    }

    public void createDestination(UUID id, UUID producer, String name, String url, String filter) {
        db.update(
                "INSERT INTO destinations(id,producer_id,name,url,event_type_filter) VALUES(?,?,?,?,?)",
                id,
                producer,
                name,
                url,
                filter);
    }

    public int updateDestination(UUID id, UUID producer, boolean enabled) {
        return db.update(
                "UPDATE destinations SET enabled=?,version=version+1 WHERE id=? AND producer_id=?",
                enabled,
                id,
                producer);
    }

    public void audit(String actor, String action, UUID id, String reason) {
        db.update(
                "INSERT INTO audit_log(id,actor_id,action,target_id,reason) VALUES(?,?,?,?,?)",
                UUID.randomUUID(),
                actor,
                action,
                id,
                reason);
    }

    public Map<String, Object> summary(UUID producer) {
        return Map.of(
                "events",
                db.queryForObject(
                        "SELECT count(*) FROM events WHERE producer_id=?", Long.class, producer),
                "statuses",
                db.queryForList(
                        "SELECT d.status,count(*) AS count FROM deliveries d JOIN events e ON e.id=d.event_id WHERE e.producer_id=? GROUP BY d.status",
                        producer),
                "oldestDueSeconds",
                db.queryForObject(
                        "SELECT COALESCE(EXTRACT(epoch FROM (now()-min(d.next_attempt_at))),0)::bigint FROM deliveries d JOIN events e ON e.id=d.event_id WHERE e.producer_id=? AND d.status IN ('PENDING','RETRY_WAIT') AND d.next_attempt_at<=now()",
                        Long.class,
                        producer));
    }
}
