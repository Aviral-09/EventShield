package com.eventshield.dto;

import java.util.UUID;

/** Internal database projection. Never serialize the password hash to clients. */
public record WorkspaceAccount(String username, String passwordHash, UUID workspaceId,
        String workspaceName, String role, boolean demo) {}
