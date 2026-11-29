package com.ledgerpay.reconciliation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerpay.reconciliation.ReconciliationDtos.RunResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/reconciliation")
public class ReconciliationController {

    private final ReconciliationService reconciliation;
    private final ObjectMapper json;

    public ReconciliationController(ReconciliationService reconciliation, ObjectMapper json) {
        this.reconciliation = reconciliation;
        this.json = json;
    }

    @PostMapping("/runs")
    @ResponseStatus(HttpStatus.CREATED)
    public RunResponse runLedgerChecks() {
        return toResponse(reconciliation.runLedgerChecks());
    }

    /** Body is CSV text: reference,type,amount */
    @PostMapping(value = "/bank-statement", consumes = MediaType.TEXT_PLAIN_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public RunResponse reconcileBankStatement(@RequestBody String csv) {
        return toResponse(reconciliation.reconcileBankStatement(csv));
    }

    @GetMapping(value = "/sample-statement", produces = "text/csv")
    public String sampleStatement(@RequestParam(defaultValue = "false") boolean discrepancies) {
        return reconciliation.sampleStatement(discrepancies);
    }

    @GetMapping("/runs")
    public List<RunResponse> recent(@RequestParam(defaultValue = "20") int limit) {
        return reconciliation.recent(Math.max(1, Math.min(limit, 100))).stream().map(this::toResponse).toList();
    }

    private RunResponse toResponse(ReconciliationRun run) {
        Object details;
        try {
            details = json.readTree(run.getDetails());
        } catch (JsonProcessingException e) {
            details = run.getDetails();
        }
        return new RunResponse(run.getId(), run.getType(), run.getStatus(), run.getSummary(), details,
                run.getStartedAt(), run.getFinishedAt());
    }
}
