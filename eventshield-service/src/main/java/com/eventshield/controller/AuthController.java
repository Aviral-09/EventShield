package com.eventshield.controller;

import com.eventshield.dto.*;
import com.eventshield.service.AccountService;
import java.security.Principal;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AccountService accounts;

    public AuthController(AccountService accounts) {
        this.accounts = accounts;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthGrant> register(@RequestBody RegisterRequest request) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(accounts.register(request));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthGrant> login(@RequestBody LoginRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(accounts.login(request));
    }

    @GetMapping("/me")
    public WorkspaceProfile me(Principal principal) {
        return accounts.profile(principal.getName());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestHeader("Authorization") String authorization) {
        if (!authorization.startsWith("Bearer es_session_")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        accounts.logout(authorization.substring(7));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/producer-key")
    public ResponseEntity<Map<String,String>> rotate(Principal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("producerKey", accounts.rotateProducerKey(principal.getName())));
    }
}
