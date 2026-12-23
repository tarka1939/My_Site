package io.github.tarka1939.mysite.proposal;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/**
 * The submit-only side. The key is checked in the filter chain (SecurityConfig), so nothing reaches
 * this class, and no body is parsed, without it. Add no second operation here without a rule there.
 */
@RestController
@RequestMapping("/api/v1/proposals")
@ConditionalOnProposalsEnabled
public class ProposalController {

    private final ProposalService service;

    public ProposalController(ProposalService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ProposalReceipt> submitProposal(@Valid @RequestBody ProposalSubmission submission) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.submit(submission));
    }
}
