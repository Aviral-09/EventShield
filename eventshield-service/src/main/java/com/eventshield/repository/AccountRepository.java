package com.eventshield.repository;

import com.eventshield.dto.WorkspaceAccount;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {
    private final JdbcTemplate db;
    private final RowMapper<WorkspaceAccount> row = (rs, n) -> new WorkspaceAccount(
            rs.getString("username"), rs.getString("password_hash"),
            rs.getObject("producer_id", UUID.class), rs.getString("name"),
            rs.getString("role"), rs.getBoolean("demo"));

    public AccountRepository(JdbcTemplate db) {
        this.db = db;
    }

    public Optional<WorkspaceAccount> find(String username) {
        return db.query("""
                SELECT a.*, p.name FROM accounts a JOIN producers p ON p.id=a.producer_id
                WHERE a.username=? AND a.enabled AND p.enabled
                """, row, username).stream().findFirst();
    }

    public void insert(String username, String hash, UUID workspaceId) {
        db.update("""
                INSERT INTO accounts(username,password_hash,producer_id,role)
                VALUES(?,?,?,'ADMIN')
                """, username, hash, workspaceId);
    }

    public void seedDemo(String username, String hash, UUID workspaceId, String role) {
        db.update("""
                INSERT INTO accounts(username,password_hash,producer_id,role,demo)
                VALUES(?,?,?,?,true)
                ON CONFLICT(username) DO UPDATE SET
                    password_hash=excluded.password_hash,enabled=true
                WHERE accounts.demo
                """, username, hash, workspaceId, role);
    }

    public void disableDemoAccounts() {
        db.update("UPDATE accounts SET enabled=false WHERE demo");
        db.update("DELETE FROM account_sessions WHERE username IN (SELECT username FROM accounts WHERE demo)");
    }

    public void createSession(String hash, String username, Instant expiry) {
        db.update("DELETE FROM account_sessions WHERE expires_at <= now()");
        db.update("INSERT INTO account_sessions(token_hash,username,expires_at) VALUES(?,?,?)",
                hash, username, java.sql.Timestamp.from(expiry));
    }

    public Optional<WorkspaceAccount> findSession(String hash) {
        return db.query("""
                SELECT a.*, p.name FROM account_sessions s
                JOIN accounts a ON a.username=s.username
                JOIN producers p ON p.id=a.producer_id
                WHERE s.token_hash=? AND s.expires_at>now() AND a.enabled AND p.enabled
                """, row, hash).stream().findFirst();
    }

    public void revokeSession(String hash) {
        db.update("DELETE FROM account_sessions WHERE token_hash=?", hash);
    }
}
