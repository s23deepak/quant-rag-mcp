package com.example.finqa.tools;

import com.example.finqa.external.CompanySymbolMatch;
import com.example.finqa.external.CompanySymbolResolver;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

@Component
public class CompanySymbolTool {

    private final CompanySymbolResolver resolver;

    public CompanySymbolTool(CompanySymbolResolver resolver) {
        this.resolver = resolver;
    }

    @McpTool(
        name = "search-company-symbols",
        description = "Resolves a company name or explicit ticker to a supported fundamentals symbol."
    )
    @org.springframework.ai.tool.annotation.Tool(
        name = "search-company-symbols",
        description = "Resolves a company name or explicit ticker to a supported fundamentals symbol."
    )
    public CompanySymbolMatch searchCompanySymbols(
            @McpToolParam(description = "Company name or ticker symbol", required = true)
            @org.springframework.ai.tool.annotation.ToolParam(description = "Company name or ticker symbol", required = true)
            String query) {
        return resolver.resolve(query);
    }
}
