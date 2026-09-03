package com.example.finqa.analysis;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AssistantChatRequest(
        @Size(max = 128, message = "sessionId must be at most 128 characters")
        String sessionId,
        @NotBlank(message = "prompt must not be blank")
        @Size(max = 4_000, message = "prompt must be at most 4000 characters")
        String prompt) {
}
