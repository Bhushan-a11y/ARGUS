package com.supplychainai.riskai.risk.internal;

import java.util.List;

import org.springframework.ai.document.Document;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.supplychainai.riskai.risk.RiskResponse;
import com.supplychainai.riskai.risk.RiskService;

@RestController
public class RiskController {

    private final RiskService riskService;

    public RiskController(RiskService riskService) {
        this.riskService = riskService;
    }

    @GetMapping("/query")
    public RiskService.Response getQueries() {
        return riskService.getQ();
    }

    @GetMapping("/async")
    public List<Document> fetchNews() {
        riskService.getQ();
        return riskService.fetch();
    }

    @GetMapping("/risk")
    public List<RiskResponse> getRiskAnalysis() {
        return riskService.getRiskScore();
    }

    @GetMapping("/automate")
    public List<RiskResponse> automate() {
        riskService.getQ();
        return riskService.getRiskScore();
    }
}
