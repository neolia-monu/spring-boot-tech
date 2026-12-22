package io.nexuspay.fraud.api;

import io.nexuspay.fraud.api.dto.FraudAlertResponse;
import io.nexuspay.fraud.api.dto.FraudEvaluationRequest;
import io.nexuspay.fraud.api.dto.FraudEvaluationResponse;
import io.nexuspay.fraud.scoring.FraudScoringService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/fraud")
public class FraudController {

    private final FraudScoringService fraudScoringService;

    public FraudController(FraudScoringService fraudScoringService) {
        this.fraudScoringService = fraudScoringService;
    }

    @GetMapping("/alerts")
    public List<FraudAlertResponse> listAlerts(@RequestParam(required = false) Integer minScore) {
        return fraudScoringService.listAlerts(minScore);
    }

    @GetMapping("/alerts/{id}")
    public FraudAlertResponse getAlert(@PathVariable UUID id) {
        return fraudScoringService.getAlert(id);
    }

    @PostMapping("/evaluate")
    public FraudEvaluationResponse evaluateDryRun(@Valid @RequestBody FraudEvaluationRequest request) {
        return fraudScoringService.evaluateDryRun(request);
    }
}
