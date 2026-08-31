package com.example.finqa.analysis;

import java.util.Map;

public record AgentToolCall(
        String tool,
        Map<String, Object> inputs,
        Object output,
        String status,
        Long durationMs) {
}
