package com.postoffice.agent.service;

import com.postoffice.agent.dto.transaction.TransactionRequest;
import com.postoffice.agent.dto.transaction.TransactionResponse;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface TransactionService {

    TransactionResponse createTransaction(TransactionRequest request);

    TransactionResponse getTransactionById(Long transactionId);

    Page<TransactionResponse> getAllTransactions(Pageable pageable);

    Page<TransactionResponse> getTransactionsByAccountId(Long accountId, Pageable pageable);

    Page<TransactionResponse> getTransactionsByAccountNumber(String accountNumber, Pageable pageable);

    Page<TransactionResponse> getTransactionsByAgentId(Long agentId, Pageable pageable);
}