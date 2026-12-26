package com.eventshield.controller;

import com.eventshield.service.IngestService;
import com.eventshield.dto.IngestResult;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class IngestController {
    private final IngestService ingest;

    public IngestController(IngestService ingest) {
        this.ingest = ingest;
    }

    @PostMapping(value = "/api/v1/events", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<IngestResult> event(HttpServletRequest req, Principal principal)
            throws Exception {
        byte[] raw = req.getInputStream().readNBytes(65537);
        if (raw.length > 65536)
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "64 KiB limit");
        var result =
                ingest.accept(
                        UUID.fromString(principal.getName()),
                        new String(raw, StandardCharsets.UTF_8));
        return ResponseEntity.status(result.duplicate() ? 200 : 202).body(result);
    }

    @RestControllerAdvice
    static class Errors {
        @ExceptionHandler(com.fasterxml.jackson.core.JsonProcessingException.class)
        ResponseEntity<ProblemDetail> json() {
            return problem(400, "Malformed JSON");
        }

        @ExceptionHandler(org.springframework.dao.DataAccessException.class)
        ResponseEntity<ProblemDetail> db() {
            return problem(503, "Database unavailable");
        }

        private ResponseEntity<ProblemDetail> problem(int s, String msg) {
            return ResponseEntity.status(s)
                    .body(ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(s), msg));
        }
    }
}
