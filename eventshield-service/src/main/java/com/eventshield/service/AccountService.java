package com.eventshield.service;

import com.eventshield.config.ShieldConfig;
import com.eventshield.dto.*;
import com.eventshield.repository.AccountRepository;
import com.eventshield.repository.ProducerRepository;
import com.eventshield.util.Crypto;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountService {
    private final AccountRepository accounts;
    private final ProducerRepository producers;
    private final BCryptPasswordEncoder passwords;
    private final ShieldConfig config;
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash;

    public AccountService(AccountRepository accounts, ProducerRepository producers,
            BCryptPasswordEncoder passwords, ShieldConfig config) {
        this.accounts = accounts;
        this.producers = producers;
        this.passwords = passwords;
        this.config = config;
        this.dummyHash = passwords.encode("unused-account-verification");
    }

    @Transactional
    public AuthGrant register(RegisterRequest input) {
        String username = normalize(input.username());
        String password = input.password();
        String name = input.workspaceName() == null ? "" : input.workspaceName().strip();
        if (!username.matches("[a-z0-9][a-z0-9._-]{2,39}") ||
                username.equals("operator") || username.equals("operator-b") || username.equals("viewer")) {
            throw bad("Use a unique 3–40 character username (letters, numbers, . _ -).");
        }
        if (!validPassword(password)) {
            throw bad("Password must have at least 10 characters and at most 72 UTF-8 bytes.");
        }
        if (name.isEmpty() || name.length() > 100 || name.chars().anyMatch(Character::isISOControl)) {
            throw bad("Workspace name must contain 1–100 printable characters.");
        }

        UUID id = UUID.randomUUID();
        String producerKey = secret("es_key_");
        try {
            producers.createProducer(id, name, Crypto.hash(producerKey));
            accounts.insert(username, passwords.encode(password), id);
            producers.seedDestination(UUID.randomUUID(), id, "Demo receiver", config.receiverUrl());
        } catch (DuplicateKeyException conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already exists.");
        }
        return grant(account(username), producerKey);
    }

    @Transactional
    public AuthGrant login(LoginRequest input) {
        var found = accounts.find(normalize(input.username()));
        String password = input.password();
        // BCrypt accepts at most 72 UTF-8 bytes; give the same error for unknown usernames.
        if (password == null || password.getBytes(StandardCharsets.UTF_8).length > 72) throw unauthorized();
        boolean valid = passwords.matches(password, found.map(WorkspaceAccount::passwordHash).orElse(dummyHash));
        if (found.isEmpty() || !valid) throw unauthorized();
        return grant(found.get(), null);
    }

    public WorkspaceProfile profile(String username) {
        return profile(account(username));
    }

    public UUID workspaceId(String username) {
        return account(username).workspaceId();
    }

    public void logout(String token) {
        accounts.revokeSession(Crypto.hash(token));
    }

    @Transactional
    public String rotateProducerKey(String username) {
        var account = account(username);
        if (account.demo()) throw bad("Demo keys are configured by environment variables.");
        String key = secret("es_key_");
        producers.updateKey(account.workspaceId(), Crypto.hash(key));
        return key;
    }

    private WorkspaceAccount account(String username) {
        return accounts.find(username).orElseThrow(this::unauthorized);
    }

    private WorkspaceProfile profile(WorkspaceAccount a) {
        return new WorkspaceProfile(a.username(), a.workspaceId(), a.workspaceName(), a.role(), a.demo());
    }

    private AuthGrant grant(WorkspaceAccount account, String producerKey) {
        String token = secret("es_session_");
        Instant expires = Instant.now().plus(8, ChronoUnit.HOURS);
        accounts.createSession(Crypto.hash(token), account.username(), expires);
        return new AuthGrant(profile(account), token, expires, producerKey);
    }

    private String secret(String prefix) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return prefix + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String normalize(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    private boolean validPassword(String value) {
        return value != null && value.codePointCount(0, value.length()) >= 10
                && value.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    private ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username, password or expired session.");
    }

    private ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
