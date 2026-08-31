package com.example.finqa.synthetic;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SyntheticFilingRepositoryTest {

    private final SyntheticFilingRepository repository = new SyntheticFilingRepository(new ObjectMapper());

    @Test
    void repository_loadsSyntheticFilings() {
        assertThat(repository.findAll()).hasSize(12);
        assertThat(repository.findAll())
                .extracting(SyntheticFiling::ticker)
                .contains("ACME", "BETA", "NWIN", "GOOG");
    }

    @Test
    void search_filtersByTickerAndYearRange() {
        assertThat(repository.search("operating income", "ACME", null, 2021, 2023, "annual_report"))
                .hasSize(3)
                .extracting(SyntheticFilingEvidence::docId)
                .containsExactly("ACME-2021-ANNUAL", "ACME-2022-ANNUAL", "ACME-2023-ANNUAL");
    }

    @Test
    void search_supportsGoogleAlias() {
        assertThat(repository.search("Google operating margin", null, null, 2021, 2023, "annual_report"))
                .hasSize(3)
                .extracting(SyntheticFilingEvidence::docId)
                .containsExactly("GOOG-2021-ANNUAL", "GOOG-2022-ANNUAL", "GOOG-2023-ANNUAL");
    }
}
