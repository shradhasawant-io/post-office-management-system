
package com.postoffice.agent.controller;

import com.postoffice.agent.dto.transaction.TransactionRequest;
import com.postoffice.agent.dto.transaction.TransactionResponse;
import com.postoffice.agent.service.TransactionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

    private final TransactionService transactionService;

    public TransactionController(TransactionService transactionService) {
        this.transactionService = transactionService;
    }

    // Create a deposit
    @PostMapping("/deposit")
    @PreAuthorize("hasRole('AGENT')")
    @ResponseStatus(HttpStatus.CREATED)
    public TransactionResponse createDeposit(@RequestBody TransactionRequest request) {
        return transactionService.createTransaction(request);
    }

    // Get a transaction by its database ID
    @GetMapping("/{transactionId}")
    @PreAuthorize("hasRole('AGENT')")
    public TransactionResponse getTransactionById(@PathVariable Long transactionId) {
        return transactionService.getTransactionById(transactionId);
    }

    // Get all transactions - ADMIN ONLY
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Page<TransactionResponse> getAllTransactions(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return transactionService.getAllTransactions(
                createPageable(page, size, "transactionId"));
    }

    // Get transaction history by internal account ID (kept for backward compatibility)
    @GetMapping("/account/{transactionAccountId}")
    @PreAuthorize("hasRole('AGENT')")
    public Page<TransactionResponse> getTransactionsByAccountId(
            @PathVariable("transactionAccountId") Long accountId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return transactionService.getTransactionsByAccountId(
                accountId, createPageable(page, size, "transactionId", Sort.Direction.ASC));
    }

    // Get transaction history by the customer account number
    @GetMapping("/account-number/{accountNumber}")
    @PreAuthorize("hasRole('AGENT')")
    public Page<TransactionResponse> getTransactionsByAccountNumber(
            @PathVariable String accountNumber,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return transactionService.getTransactionsByAccountNumber(
                accountNumber, createPageable(page, size, "transactionId", Sort.Direction.ASC));
    }

    // Get transaction by agent
    @GetMapping("/agents/{agentId}")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<TransactionResponse> getTransactionsByAgent(
            @PathVariable Long agentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return transactionService.getTransactionsByAgentId(
                agentId, createPageable(page, size, "transactionId"));
    }

    private Pageable createPageable(int page, int size, String sortProperty) {
        return createPageable(page, size, sortProperty, Sort.Direction.DESC);
    }

    private Pageable createPageable(
            int page, int size, String sortProperty, Sort.Direction direction) {
        if (page < 0) {
            throw new IllegalArgumentException("Page number must be zero or greater");
        }
        if (size < 1 || size > 100) {
            throw new IllegalArgumentException("Page size must be between 1 and 100");
        }
        return PageRequest.of(page, size, Sort.by(direction, sortProperty));
    }
}
