package com.postoffice.agent.service;

import com.postoffice.agent.dto.account.AccountRequest;
import com.postoffice.agent.dto.account.AccountResponse;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface AccountService {

    AccountResponse createAccount(AccountRequest request);

    AccountResponse getAccountById(Long accountId);

    Page<AccountResponse> getAllAccounts(Pageable pageable);

    AccountResponse updateAccount(Long accountId, AccountRequest request);

    Page<AccountResponse> getAccountsByAgentId(Long agentId, Pageable pageable);

    Page<AccountResponse> searchAccounts(String filter, String value, Pageable pageable);
}
