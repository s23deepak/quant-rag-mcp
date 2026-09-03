package com.example.finqa.analysis;

import java.util.Map;

import com.example.finqa.tools.FinancialMathTools;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PromptAnalysisServiceTest {

    private final PromptAnalysisService service = new PromptAnalysisService(
            new FinancialMathTools(new SimpleMeterRegistry()),
            this::interpret);

    @Test
    void analyze_calculatesOperatingMarginFromPrompt() {
        AnalysisResponse response = service.analyze(
                "Calculate operating margin with operating income 25 and net sales 100");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.metric()).isEqualTo("Operating margin");
        assertThat(response.tool()).isEqualTo("calculate-operating-margin");
        assertThat(response.result()).isEqualTo(25.0);
        assertThat(response.answer()).isEqualTo("The operating margin is 25.00%");
        assertThat(response.extractedNumbers())
                .containsExactly(new NumberEntry("operatingIncome", 25.0), new NumberEntry("netSales", 100.0));
    }

    @Test
    void analyze_returnsMissingInputsForIncompletePrompt() {
        AnalysisResponse response = service.analyze("Calculate quick ratio with current assets 300");

        assertThat(response.status()).isEqualTo("needs_input");
        assertThat(response.metric()).isEqualTo("Quick ratio");
        assertThat(response.missingInputs()).containsExactly("inventory", "currentLiabilities");
    }

    @Test
    void analyze_usesNamedLlmInputsInsteadOfPromptNumberOrder() {
        AnalysisResponse response = service.analyze(
                "Current liabilities are 150 and current assets are 300. Calculate the current ratio.");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.result()).isEqualTo(2.0);
        assertThat(response.extractedNumbers())
                .containsExactly(new NumberEntry("currentAssets", 300.0), new NumberEntry("currentLiabilities", 150.0));
    }

    @Test
    void analyze_requiresLlmInterpreter() {
        PromptAnalysisService unavailableService = new PromptAnalysisService(
                new FinancialMathTools(new SimpleMeterRegistry()),
                ignored -> CalculationPromptInterpretation.unavailable("No LLM in test."));

        AnalysisResponse response = unavailableService.analyze(
                "Calculate current ratio with current assets 300 and current liabilities 150");

        assertThat(response.status()).isEqualTo("needs_input");
        assertThat(response.missingInputs()).containsExactly("LLM calculation interpreter");
    }

    private CalculationPromptInterpretation interpret(String prompt) {
        if (prompt.contains("operating income 25")) {
            return new CalculationPromptInterpretation(
                    "operating_margin",
                    Map.of("operatingIncome", 25.0, "netSales", 100.0),
                    "complete",
                    "test interpretation");
        }
        if (prompt.contains("quick ratio")) {
            return new CalculationPromptInterpretation(
                    "quick_ratio",
                    Map.of("currentAssets", 300.0),
                    "needs_input",
                    "test interpretation");
        }
        if (prompt.contains("Current liabilities are 150")) {
            return new CalculationPromptInterpretation(
                    "current_ratio",
                    Map.of("currentLiabilities", 150.0, "currentAssets", 300.0),
                    "complete",
                    "test interpretation");
        }
        return new CalculationPromptInterpretation(
                "current_ratio",
                Map.of("currentAssets", 300.0, "currentLiabilities", 150.0),
                "complete",
                "test interpretation");
    }
}
