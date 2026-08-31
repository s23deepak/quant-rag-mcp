package com.example.finqa.analysis;

import java.util.Map;

public record AssistantToolCallRequest(
        String tool,
        Map<String, Object> arguments) {

    public AssistantToolCallRequest {
        arguments = arguments == null ? Map.of() : Map.copyOf(arguments);
    }
}
