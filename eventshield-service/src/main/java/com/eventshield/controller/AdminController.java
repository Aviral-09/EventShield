package com.eventshield.controller;

import com.eventshield.service.AdminService;
import java.security.Principal;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {
    private final AdminService service;

    public AdminController(AdminService service) {
        this.service = service;
    }

    @GetMapping("/events")
    public Map<String, Object> events(
            Principal p,
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "") String type,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size) {
        return service.events(p.getName(), status, type, page, size);
    }

    @GetMapping("/events/{id}")
    public Map<String, Object> event(Principal p, @PathVariable UUID id) {
        return service.event(p.getName(), id);
    }

    @GetMapping("/deliveries/{id}/attempts")
    public List<Map<String, Object>> attempts(Principal p, @PathVariable UUID id) {
        return service.attempts(p.getName(), id);
    }

    @PostMapping("/deliveries/{id}/replay")
    public ResponseEntity<Map<String, Object>> replay(
            Principal p, @PathVariable UUID id, @RequestBody Map<String, String> input) {
        return ResponseEntity.accepted()
                .body(service.replay(p.getName(), id, input.getOrDefault("reason", "")));
    }

    @GetMapping("/destinations")
    public List<Map<String, Object>> destinations(Principal p) {
        return service.destinations(p.getName());
    }

    @PostMapping("/destinations")
    public ResponseEntity<Map<String, Object>> create(
            Principal p, @RequestBody Map<String, String> input) {
        return ResponseEntity.status(201)
                .body(
                        service.create(
                                p.getName(),
                                input.get("url"),
                                input.get("name"),
                                input.getOrDefault("eventType", "*")));
    }

    @PatchMapping("/destinations/{id}")
    public Map<String, Object> edit(
            Principal p, @PathVariable UUID id, @RequestBody Map<String, Object> input) {
        return service.edit(p.getName(), id, input.get("enabled"));
    }

    @GetMapping("/summary")
    public Map<String, Object> summary(Principal p) {
        return service.summary(p.getName());
    }
}
