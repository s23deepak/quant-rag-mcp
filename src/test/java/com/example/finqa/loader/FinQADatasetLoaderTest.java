package com.example.finqa.loader;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FinQADatasetLoaderTest {

    @Test
    void renderTableAsMarkdown_empty() {
        assertThat(FinQADatasetLoader.renderTableAsMarkdown(null)).isEmpty();
        assertThat(FinQADatasetLoader.renderTableAsMarkdown(List.of())).isEmpty();
    }

    @Test
    void renderTableAsMarkdown_rendersHeaderAndSeparator() {
        List<List<String>> table = List.of(
                List.of("Metric", "2019", "2020"),
                List.of("Revenue", "100", "150"),
                List.of("Operating Income", "10", "20"));

        String markdown = FinQADatasetLoader.renderTableAsMarkdown(table);

        String expected = """
                | Metric | 2019 | 2020 |
                | --- | --- | --- |
                | Revenue | 100 | 150 |
                | Operating Income | 10 | 20 |
                """;
        assertThat(markdown).isEqualTo(expected);
    }
}
