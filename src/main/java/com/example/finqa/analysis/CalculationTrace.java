package com.example.finqa.analysis;

import java.util.List;

public record CalculationTrace(
        String tool,
        String formula,
        List<NumberEntry> inputs,
        Double result) {
}
