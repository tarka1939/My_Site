package io.github.tarka1939.mysite.proposal;

import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.github.tarka1939.mysite.PageResponse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** The admin's inbox: list, review, approve, reject. */
@RestController
@RequestMapping("/api/v1/admin/proposals")
@Validated
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProposalsEnabled
public class AdminProposalController {

    private final ProposalService service;

    public AdminProposalController(ProposalService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<PageResponse<ProposalResponse>> listProposals(
        @RequestParam(defaultValue = "0") @Min(0) int page,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
        @RequestParam(required = false) ProposalStatus status
    ) {
        // The id breaks ties, so equal timestamps cannot repeat or skip a row across pages.
        Sort newestFirst = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
        return ResponseEntity.ok(service.list(status, PageRequest.of(page, size, newestFirst)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ProposalDetailResponse> getProposal(@PathVariable UUID id) {
        return ResponseEntity.ok(service.get(id));
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<ProposalResponse> approveProposal(
        @PathVariable UUID id, @Valid @RequestBody ProposalApproval approval
    ) {
        return ResponseEntity.ok(service.approve(id, approval));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<ProposalResponse> rejectProposal(@PathVariable UUID id) {
        return ResponseEntity.ok(service.reject(id));
    }
}
