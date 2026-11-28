package com.postoffice.agent.controller;

import com.postoffice.agent.dto.account.AccountRequest;
import com.postoffice.agent.dto.account.AccountResponse;
import com.postoffice.agent.service.AccountService;
import jakarta.validation.Valid;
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
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    // CREATE ACCOUNT
    @PostMapping
    @PreAuthorize("hasRole('AGENT')")
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse createAccount(@Valid @RequestBody AccountRequest request) {
        return accountService.createAccount(request);
    }

    // GET BY ACCOUNT ID
    @GetMapping("/{accountId}")
    @PreAuthorize("hasRole('AGENT')")
    public AccountResponse getAccountById(@PathVariable Long accountId) {
        return accountService.getAccountById(accountId);
    }

    // GET ALL ACCOUNTS
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Page<AccountResponse> getAllAccounts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return accountService.getAllAccounts(createPageable(page, size, "accountId"));
    }


    // UPDATE ACCOUNT
    @PutMapping("/{accountId}")
    @PreAuthorize("hasRole('AGENT')")
    public AccountResponse updateAccount(@PathVariable Long accountId, @Valid @RequestBody AccountRequest request) {
        return accountService.updateAccount(accountId, request);
    }

    // GET ACCOUNTS BY AGENT
    @GetMapping("/agents/{agentId}")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<AccountResponse> getAccountsByAgent(
            @PathVariable Long agentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return accountService.getAccountsByAgentId(
                agentId, createPageable(page, size, "accountId"));
    }

    // Search Accounts
    @GetMapping("/search")
    @PreAuthorize("hasRole('AGENT')")
    public Page<AccountResponse> searchAccounts(
            @RequestParam String filter,
            @RequestParam String value,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return accountService.searchAccounts(filter, value,
                createPageable(page, size, "accountId"));
    }

    private Pageable createPageable(int page, int size, String sortProperty) {
        if (page < 0) {
            throw new IllegalArgumentException("Page number must be zero or greater");
        }
        if (size < 1 || size > 100) {
            throw new IllegalArgumentException("Page size must be between 1 and 100");
        }
        return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, sortProperty));
    }
}
