package com.eventshield.dto;

import java.util.UUID;

public record WorkspaceProfile(String username, UUID workspaceId, String workspaceName,
        String role, boolean demo) {}
