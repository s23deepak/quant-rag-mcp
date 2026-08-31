package com.example.finqa.analysis;

import java.util.List;

public record ResearchEvaluation(
        String status,
        List<String> checksPassed,
        List<String> warnings) {
}
