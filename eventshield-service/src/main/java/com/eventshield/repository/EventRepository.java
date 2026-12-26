package com.eventshield.repository;

import java.util.List;
import java.util.UUID;
import com.eventshield.dto.DestinationRoute;
import com.eventshield.dto.ExistingEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class EventRepository {
    private final JdbcTemplate db;

    public EventRepository(JdbcTemplate db) {
        this.db = db;
    }

    public List<DestinationRoute> findRoutes(UUID producer, String type) {
        return db.query(
                "SELECT id,url,signing_key_ref FROM destinations WHERE producer_id=? AND enabled AND (event_type_filter='*' OR event_type_filter=?)",
                (rs, row) ->
                        new DestinationRoute(
                                rs.getObject("id", UUID.class),
                                rs.getString("url"),
                                rs.getString("signing_key_ref")),
                producer,
                type);
    }

    public int insertEvent(
            UUID event,
            UUID producer,
            String id,
            String type,
            String payload,
            String hash,
            int routeCount) {
        return db.update(
                "INSERT INTO events(id,producer_id,external_event_id,event_type,payload,payload_sha256,route_count) VALUES(?,?,?,?,?::jsonb,?,?) ON CONFLICT(producer_id,external_event_id) DO NOTHING",
                event,
                producer,
                id,
                type,
                payload,
                hash,
                routeCount);
    }

    public ExistingEvent findExisting(UUID producer, String id) {
        return db.queryForObject(
                "SELECT id,payload_sha256,route_count FROM events WHERE producer_id=? AND external_event_id=?",
                (rs, row) ->
                        new ExistingEvent(
                                rs.getObject("id", UUID.class),
                                rs.getString("payload_sha256"),
                                rs.getInt("route_count")),
                producer,
                id);
    }

    public void insertDelivery(UUID event, DestinationRoute route) {
        db.update(
                "INSERT INTO deliveries(id,event_id,destination_id,target_url_snapshot,key_ref_snapshot,status) VALUES(?,?,?,?,?,'PENDING')",
                UUID.randomUUID(),
                event,
                route.id(),
                route.url(),
                route.signingKeyRef());
    }
}
