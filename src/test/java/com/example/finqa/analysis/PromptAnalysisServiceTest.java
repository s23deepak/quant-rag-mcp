package com.example.finqa.analysis;

import com.example.finqa.tools.FinancialMathTools;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PromptAnalysisServiceTest {

    private final PromptAnalysisService service = new PromptAnalysisService(
            new FinancialMathTools(new SimpleMeterRegistry()));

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
}
