package com.example.finqa.tools;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FinancialMathToolsTest {

    private final FinancialMathTools tools = new FinancialMathTools(new SimpleMeterRegistry());

    @Test
    void operatingMargin_happyPath() {
        assertThat(tools.calculateOperatingMargin(12345, 45678))
                .isCloseTo(27.0261, org.assertj.core.data.Offset.offset(0.001));
    }

    @Test
    void operatingMargin_zeroNetSales_isGuarded() {
        assertThat(tools.calculateOperatingMargin(1.0, 0.0)).isEqualTo(0.0);
    }

    @Test
    void debtToEquity_happyPath() {
        assertThat(tools.calculateDebtToEquity(200, 100)).isEqualTo(2.0);
    }

    @Test
    void currentRatio_happyPath() {
        assertThat(tools.calculateCurrentRatio(300, 150)).isEqualTo(2.0);
    }

    @Test
    void quickRatio_happyPath() {
        assertThat(tools.calculateQuickRatio(300, 50, 150))
                .isCloseTo(1.6667, org.assertj.core.data.Offset.offset(0.0001));
    }

    @Test
    void quickRatio_zeroLiabilities_isGuarded() {
        assertThat(tools.calculateQuickRatio(300, 50, 0)).isEqualTo(0.0);
    }

    @Test
    void roe_happyPath() {
        assertThat(tools.calculateReturnOnEquity(50, 200)).isEqualTo(25.0);
    }

    @Test
    void percentageChange_happyPath() {
        assertThat(tools.calculatePercentageChange(100, 120)).isEqualTo(20.0);
    }

    @Test
    void eps_happyPath() {
        assertThat(tools.calculateEps(1_000_000, 100_000)).isEqualTo(10.0);
    }

    @Test
    void eps_zeroShares_isGuarded() {
        assertThat(tools.calculateEps(1_000_000, 0)).isEqualTo(0.0);
    }

    @Test
    void peRatio_happyPath() {
        assertThat(tools.calculatePeRatio(150, 5)).isEqualTo(30.0);
    }

    @Test
    void peRatio_zeroEps_isGuarded() {
        assertThat(tools.calculatePeRatio(150, 0)).isEqualTo(0.0);
    }

    @Test
    void ebitdaMargin_happyPath() {
        assertThat(tools.calculateEbitdaMargin(50000, 200000)).isEqualTo(25.0);
    }
}
