package com.example.finqa.demo;

import java.util.Map;

import com.example.finqa.tools.FinancialMathTools;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DemoControllerTest {

    private final DemoController controller = new DemoController(
            new FinancialMathTools(new SimpleMeterRegistry()));

    @Test
    void percentageChange_returnsTrace() {
        Map<String, Object> response = controller.percentageChange(100, 125);

        assertThat(response)
                .containsEntry("tool", "calculate-percentage-change")
                .containsEntry("result", 25.0)
                .containsEntry("answer", "The percentage change is 25.00%");
        assertThat(response.get("extractedNumbers"))
                .isEqualTo(Map.of("oldValue", 100.0, "newValue", 125.0));
    }

    @Test
    void operatingMargin_returnsTrace() {
        Map<String, Object> response = controller.operatingMargin(25, 100);

        assertThat(response)
                .containsEntry("tool", "calculate-operating-margin")
                .containsEntry("result", 25.0)
                .containsEntry("answer", "The operating margin is 25.00%");
    }
}
