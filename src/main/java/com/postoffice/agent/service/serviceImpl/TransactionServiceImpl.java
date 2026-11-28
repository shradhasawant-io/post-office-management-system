package com.postoffice.agent.service.serviceImpl;

import com.postoffice.agent.dto.transaction.TransactionRequest;
import com.postoffice.agent.dto.transaction.TransactionResponse;
import com.postoffice.agent.entity.Account;
import com.postoffice.agent.entity.Customer;
import com.postoffice.agent.entity.Transaction;
import com.postoffice.agent.enums.AccountStatus;
import com.postoffice.agent.enums.TransactionType;
import com.postoffice.agent.exception.BusinessException;
import com.postoffice.agent.exception.ResourceNotFoundException;
import com.postoffice.agent.mapper.TransactionMapper;
import com.postoffice.agent.repository.AccountRepository;
import com.postoffice.agent.repository.TransactionRepository;
import com.postoffice.agent.security.AuthenticatedAgentService;
import com.postoffice.agent.service.TransactionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.HashMap;
import java.util.Map;
import java.time.LocalDate;

@Slf4j
@Service
public class TransactionServiceImpl implements TransactionService {

    private final TransactionRepository transactionRepository;
    private final AccountRepository accountRepository;
    private final AuthenticatedAgentService authenticatedAgentService;
    private final DailyTransactionNumberGenerator transactionNumberGenerator;

    public TransactionServiceImpl(
            TransactionRepository transactionRepository,
            AccountRepository accountRepository,
            AuthenticatedAgentService authenticatedAgentService,
            DailyTransactionNumberGenerator transactionNumberGenerator) {

        this.transactionRepository = transactionRepository;
        this.accountRepository = accountRepository;
        this.authenticatedAgentService = authenticatedAgentService;
        this.transactionNumberGenerator = transactionNumberGenerator;
    }

    // Create a deposit transaction. The account lock serializes balance updates.
    @Override
    @Transactional
    public TransactionResponse createTransaction(TransactionRequest request) {

        if (request == null) {
            throw new BusinessException("Deposit request is required");
        }

        String requestedAccountNumber = request.getTransactionAccountNumber();
        if (requestedAccountNumber != null && !requestedAccountNumber.isBlank()) {
            requestedAccountNumber = requestedAccountNumber.trim();
            if (requestedAccountNumber.length() > 18) {
                throw new BusinessException("Account number must not exceed 18 characters");
            }
            if (request.getTransactionAccountId() != null) {
                throw new BusinessException(
                        "Provide account number only; do not provide both account number and account ID");
            }
        } else if (request.getTransactionAccountId() == null) {
            throw new BusinessException("Account number is required");
        }

        if (request.getTransactionAmount() == null
                || request.getTransactionAmount().signum() <= 0) {
            throw new BusinessException("Transaction amount must be greater than zero");
        }

        Long authenticatedAgentId = authenticatedAgentService.getAuthenticatedAgentId();
        String idempotencyKey = normalizeIdempotencyKey(request.getIdempotencyKey());

        // Fast path for retries where the original request has already committed.
        Transaction existing = findMatchingIdempotentTransaction(idempotencyKey, request);
        if (existing != null) {
            validateAccountOwnership(existing.getTransactionAccountId(), authenticatedAgentId);
            return toResponseWithInstallmentCount(existing);
        }

        // New clients identify the account by its public account number.
        // Legacy clients may continue using the internal ID during migration.
        Account account;
        if (requestedAccountNumber != null) {
            account = accountRepository
                    .findByAccountNumberAndAgentIdForUpdate(
                            requestedAccountNumber,
                            authenticatedAgentId
                    )
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Account not found for the provided account number"));
        } else {
            account = accountRepository.findByIdForUpdate(request.getTransactionAccountId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Account not found with id: " + request.getTransactionAccountId()));
        }

        // Account-number lookup is already ownership-scoped in the repository.
        // Legacy ID-based requests were checked immediately after loading.

        if (account.getAccountStatus() != AccountStatus.ACTIVE) {
            throw new BusinessException("Transaction cannot be performed on an inactive account");
        }

        // Re-check after acquiring the account lock: two concurrent retries can both
        // pass the fast path before either request commits.
        existing = findMatchingIdempotentTransaction(idempotencyKey, request);
        if (existing != null) {
            validateAccountOwnership(existing.getTransactionAccountId(), authenticatedAgentId);
            return toResponseWithInstallmentCount(existing);
        }

        account.setBalance(account.getBalance().add(request.getTransactionAmount()));
        accountRepository.save(account);

        Transaction transaction = TransactionMapper.toEntity(request);
        transaction.setTransactionAccountId(account);
        transaction.setTransactionType(TransactionType.DEPOSIT);
        // The transaction number is generated after its business date is known.
        // NULL is used only during this uncommitted insert; the final number is
        // assigned before the enclosing @Transactional method can commit.
        transaction.setTransactionNumber(null);
        transaction.setTransactionAmount(request.getTransactionAmount());
        transaction.setBalance(account.getBalance());

        if (transaction.getTransactionDate() == null) {
            transaction.setTransactionDate(LocalDate.now());
        }

        Transaction savedTransaction = transactionRepository.saveAndFlush(transaction);
        savedTransaction.setTransactionNumber(
                generateDailyTransactionNumber(savedTransaction.getTransactionDate())
        );
        savedTransaction = transactionRepository.saveAndFlush(savedTransaction);

        log.info(
                "Transaction {} created by Agent {} for Account {}. Amount: {}, New Balance: {}",
                savedTransaction.getTransactionId(),
                authenticatedAgentId,
                account.getAccountId(),
                request.getTransactionAmount(),
                account.getBalance()
        );

        return toResponseWithInstallmentCount(savedTransaction);
    }

    /**
     * Generates TXN + YYMMDD + four-digit daily sequence, for example
     * TXN2610300001. The counter row is incremented atomically by MySQL.
     * The sequence update and transaction insert participate in the same
     * Spring transaction, so a failed deposit rolls both back.
     */
    private String generateDailyTransactionNumber(LocalDate transactionDate) {
        return transactionNumberGenerator.generate(transactionDate);
    }

    private String normalizeIdempotencyKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String normalized = key.trim();
        if (normalized.length() > 100) {
            throw new BusinessException("Idempotency key must not exceed 100 characters");
        }
        return normalized;
    }

    private Transaction findMatchingIdempotentTransaction(
            String idempotencyKey,
            TransactionRequest request) {

        if (idempotencyKey == null) {
            return null;
        }

        Optional<Transaction> existing = transactionRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isEmpty()) {
            return null;
        }

        Transaction transaction = existing.get();
        boolean sameAccount = false;
        if (transaction.getTransactionAccountId() != null) {
            if (request.getTransactionAccountNumber() != null
                    && !request.getTransactionAccountNumber().isBlank()) {
                sameAccount = transaction.getTransactionAccountId().getAccountNumber()
                        .equals(request.getTransactionAccountNumber().trim());
            } else {
                sameAccount = request.getTransactionAccountId() != null
                        && transaction.getTransactionAccountId().getAccountId()
                        .equals(request.getTransactionAccountId());
            }
        }
        boolean sameAmount = transaction.getTransactionAmount() != null
                && transaction.getTransactionAmount().compareTo(request.getTransactionAmount()) == 0;
        boolean samePaymentMode = transaction.getPaymentMode() == request.getPaymentMode();
        boolean sameRemarks = java.util.Objects.equals(
                normalizeRemarks(transaction.getRemarks()),
                normalizeRemarks(request.getRemarks()));

        if (!sameAccount || !sameAmount || !samePaymentMode || !sameRemarks) {
            throw new BusinessException(
                    "This idempotency key was already used for a different deposit request");
        }

        return transaction;
    }

    private String normalizeRemarks(String remarks) {
        return remarks == null || remarks.isBlank() ? null : remarks.trim();
    }

    private TransactionResponse toResponseWithInstallmentCount(Transaction transaction) {
        TransactionResponse response = TransactionMapper.toResponse(transaction);
        if (transaction.getTransactionType() == TransactionType.DEPOSIT
                && transaction.getTransactionAccountId() != null
                && transaction.getTransactionId() != null) {
            response.setInstallmentCount(
                    transactionRepository
                            .countByTransactionAccountId_AccountIdAndTransactionTypeAndTransactionIdLessThanEqual(
                                    transaction.getTransactionAccountId().getAccountId(),
                                    TransactionType.DEPOSIT,
                                    transaction.getTransactionId()
                            )
            );
        } else {
            response.setInstallmentCount(null);
        }
        return response;
    }

    private Page<TransactionResponse> toTransactionResponsePage(Page<Transaction> transactions) {
        List<Long> transactionIds = transactions.getContent().stream()
                .filter(t -> t.getTransactionType() == TransactionType.DEPOSIT)
                .map(Transaction::getTransactionId)
                .toList();

        Map<Long, Long> installmentCounts = new HashMap<>();
        if (!transactionIds.isEmpty()) {
            transactionRepository.countInstallmentsByTransactionIds(
                            transactionIds, TransactionType.DEPOSIT)
                    .forEach(row -> installmentCounts.put(
                            (Long) row[0], ((Number) row[1]).longValue()));
        }

        return transactions.map(transaction -> {
            TransactionResponse response = TransactionMapper.toResponse(transaction);
            if (transaction.getTransactionType() == TransactionType.DEPOSIT) {
                response.setInstallmentCount(
                        installmentCounts.getOrDefault(transaction.getTransactionId(), 0L));
            } else {
                response.setInstallmentCount(null);
            }
            return response;
        });
    }

    private void validatePageable(Pageable pageable) {
        if (pageable == null || pageable.getPageNumber() < 0
                || pageable.getPageSize() < 1 || pageable.getPageSize() > 100) {
            throw new BusinessException("Page must be non-negative and page size must be between 1 and 100");
        }
    }

    //Get Transaction By ID
    @Override
    @Transactional(readOnly = true)
    public TransactionResponse getTransactionById(Long transactionId) {

        Long authenticatedAgentId = authenticatedAgentService.getAuthenticatedAgentId();

        log.info("Agent {} attempting to access Transaction {}", authenticatedAgentId, transactionId);

        Optional<Transaction> transactionOptional = transactionRepository.findById(transactionId);

        if (transactionOptional.isEmpty()) {
            log.warn("Transaction {} not found", transactionId);

            throw new ResourceNotFoundException("Transaction not found with id: " + transactionId);
        }


        Transaction transaction = transactionOptional.get();

        // Ownership Check
        Account account = transaction.getTransactionAccountId();

        validateAccountOwnership(account, authenticatedAgentId);

        return toResponseWithInstallmentCount(transaction);
    }

    // Get all transactions - ADMIN ACCESS
    @Override
    @Transactional(readOnly = true)
    public Page<TransactionResponse> getAllTransactions(Pageable pageable) {
        validatePageable(pageable);
        return toTransactionResponsePage(transactionRepository.findAll(pageable));
    }

    // Get transaction history for an account, preserving ownership validation.
    @Override
    @Transactional(readOnly = true)
    public Page<TransactionResponse> getTransactionsByAccountId(Long accountId, Pageable pageable) {
        validatePageable(pageable);
        Long authenticatedAgentId = authenticatedAgentService.getAuthenticatedAgentId();

        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found with id: " + accountId));
        validateAccountOwnership(account, authenticatedAgentId);

        return toTransactionResponsePage(
                transactionRepository.findByTransactionAccountId_AccountId(
                        accountId, pageable));
    }


    // Get transaction history by customer-facing account number.
    // The account lookup is scoped to the authenticated agent to prevent cross-agent access.
    @Override
    @Transactional(readOnly = true)
    public Page<TransactionResponse> getTransactionsByAccountNumber(
            String accountNumber, Pageable pageable) {
        validatePageable(pageable);
        if (accountNumber == null || accountNumber.isBlank()) {
            throw new BusinessException("Account number is required");
        }

        Long authenticatedAgentId = authenticatedAgentService.getAuthenticatedAgentId();
        String normalizedAccountNumber = accountNumber.trim();

        Account account = accountRepository
                .findByAccountNumberAndCustomer_Agent_AgentId(
                        normalizedAccountNumber,
                        authenticatedAgentId
                )
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Account not found for the provided account number"
                ));

        Page<TransactionResponse> responses = toTransactionResponsePage(
                transactionRepository.findByTransactionAccountId_AccountId(
                        account.getAccountId(), pageable));

        log.info(
                "Returning {} transactions for Account Number {} to Agent {}",
                responses.getNumberOfElements(),
                normalizedAccountNumber,
                authenticatedAgentId
        );
        return responses;
    }

    // Admin Access
    @Override
    @Transactional(readOnly = true)
    public Page<TransactionResponse> getTransactionsByAgentId(Long agentId, Pageable pageable) {
        validatePageable(pageable);
        return toTransactionResponsePage(
                transactionRepository.findByTransactionAccountId_Customer_Agent_AgentId(
                        agentId, pageable));
    }


    //Account Ownership Validation
    private void validateAccountOwnership(Account account, Long authenticatedAgentId) {

        if (!isAccountOwnedByAgent(
                account,
                authenticatedAgentId)) {

            log.warn("Unauthorized transaction access attempt. " +
                            "Agent {} attempted to access Account {} " +
                            "belonging to another Agent",
                    authenticatedAgentId,
                    account.getAccountId()
            );

            throw new AccessDeniedException(
                    "You are not authorized to access transactions " +
                            "for this account"
            );
        }
    }

    //Check Account Ownership
    private boolean isAccountOwnedByAgent(Account account, Long authenticatedAgentId) {
        if (account == null) {
            return false;
        }

        Customer customer = account.getCustomer();

        if (customer == null) {
            return false;
        }

        if (customer.getAgent() == null) {
            return false;
        }

        Long customerAgentId = customer.getAgent().getAgentId();

        return authenticatedAgentId.equals(customerAgentId);
    }

}