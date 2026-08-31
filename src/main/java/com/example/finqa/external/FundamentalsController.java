package com.example.finqa.external;

import com.example.finqa.tools.FinancialStatementTool;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/fundamentals")
public class FundamentalsController {

    private final FinancialStatementTool tool;

    public FundamentalsController(FinancialStatementTool tool) {
        this.tool = tool;
    }

    @GetMapping("/statements")
    public FinancialStatementResult statements(
            @RequestParam String symbol,
            @RequestParam(required = false) String company,
            @RequestParam(required = false) Integer startYear,
            @RequestParam(required = false) Integer endYear,
            @RequestParam(defaultValue = "income_statement") String statementType,
            @RequestParam(defaultValue = "annual") String period) {
        return tool.getFinancialStatements(symbol, company, startYear, endYear, statementType, period);
    }
}
