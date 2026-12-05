package com.supplychainai.riskai.risk.internal;

import java.util.List;

import org.springframework.ai.document.Document;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
    public RiskService.Response getQueries(
            @RequestParam(required = false) Long supplierId,
            Authentication authentication) {
        return riskService.getQ(resolveSupplierId(supplierId, authentication));
    }

    @GetMapping("/async")
    public List<Document> fetchNews(
            @RequestParam(required = false) Long supplierId,
            Authentication authentication) {
        return riskService.fetch(resolveSupplierId(supplierId, authentication));
    }

    @GetMapping("/risk")
    public List<RiskResponse> getRiskAnalysis(
            @RequestParam(required = false) Long supplierId,
            Authentication authentication) {
        return riskService.getRiskScore(resolveSupplierId(supplierId, authentication));
    }

    @GetMapping("/automate")
    public List<RiskResponse> automate(
            @RequestParam(required = false) Long supplierId,
            Authentication authentication) {
        return riskService.getRiskScore(resolveSupplierId(supplierId, authentication));
    }

    private Long resolveSupplierId(Long supplierId, Authentication authentication) {
        if (supplierId != null) {
            return supplierId;
        }
        if (authentication != null && authentication.isAuthenticated()) {
            try {
                return Long.valueOf(authentication.getName());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
