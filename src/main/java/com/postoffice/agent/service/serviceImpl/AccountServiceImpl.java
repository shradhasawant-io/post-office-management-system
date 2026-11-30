package com.postoffice.agent.service.serviceImpl;

import com.postoffice.agent.dto.account.AccountRequest;
import com.postoffice.agent.dto.account.AccountResponse;
import com.postoffice.agent.entity.Account;
import com.postoffice.agent.entity.Agent;
import com.postoffice.agent.entity.Customer;
import com.postoffice.agent.entity.Transaction;
import com.postoffice.agent.enums.AccountStatus;
import com.postoffice.agent.enums.CustomerStatus;
import com.postoffice.agent.enums.AccountType;
import com.postoffice.agent.enums.Frequency;
import com.postoffice.agent.enums.PaymentMode;
import com.postoffice.agent.enums.TransactionType;
import com.postoffice.agent.exception.BusinessException;
import com.postoffice.agent.exception.ResourceNotFoundException;
import com.postoffice.agent.mapper.AccountMapper;
import com.postoffice.agent.repository.AccountRepository;
import com.postoffice.agent.repository.CustomerRepository;
import com.postoffice.agent.repository.TransactionRepository;
import com.postoffice.agent.security.AuthenticatedAgentService;
import com.postoffice.agent.service.AccountService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import java.time.LocalDate;
import java.math.BigDecimal;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Locale;
import java.util.UUID;
import jakarta.persistence.criteria.Predicate;

@Slf4j
@Service
public class AccountServiceImpl implements AccountService {

    private final AccountRepository accountRepository;
    private final CustomerRepository customerRepository;
    private final AuthenticatedAgentService authenticatedAgentService;
    private final TransactionRepository transactionRepository;
    private final DailyTransactionNumberGenerator transactionNumberGenerator;

    public AccountServiceImpl(
            AccountRepository accountRepository,
            CustomerRepository customerRepository,
            AuthenticatedAgentService authenticatedAgentService,
            TransactionRepository transactionRepository,
            DailyTransactionNumberGenerator transactionNumberGenerator) {

        this.accountRepository = accountRepository;
        this.customerRepository = customerRepository;
        this.authenticatedAgentService = authenticatedAgentService;
        this.transactionRepository = transactionRepository;
        this.transactionNumberGenerator = transactionNumberGenerator;
    }

    // Create Account and record the opening deposit as installment #1 atomically.
    @Override
    @Transactional
    public AccountResponse createAccount(AccountRequest request) {

        if (request == null
                || ((request.getCustomerCode() == null || request.getCustomerCode().isBlank())
                && request.getCustomerId() == null)) {
            throw new BusinessException("Customer Code is required");
        }
        if (request.getDepositAmount() == null || request.getDepositAmount().signum() <= 0) {
            throw new BusinessException("Opening deposit amount must be greater than zero");
        }
        if (request.getStartDate() == null) {
            throw new BusinessException("Account start date is required");
        }
        if (request.getEndDate() != null
                && !request.getEndDate().isAfter(request.getStartDate())) {
            throw new BusinessException("Account end date must be after start date");
        }

        String creationKey = normalizeCreationIdempotencyKey(request.getIdempotencyKey());
        PaymentMode openingPaymentMode = request.getPaymentMode() == null
                ? PaymentMode.CASH : request.getPaymentMode();

        Agent authenticatedAgent = authenticatedAgentService.getAuthenticatedAgent();
        Long agentId = authenticatedAgent.getAgentId();

        // A retry with the same key returns the original account without another installment.
        Account existing = accountRepository.findByCreationIdempotencyKey(creationKey)
                .orElse(null);
        if (existing != null) {
            validateCustomerOwnership(existing.getCustomer(), agentId);
            validateSameAccountCreationRequest(existing, request, openingPaymentMode);
            return toAccountResponseWithInstallmentCount(existing);
        }

        Customer customer = resolveCustomerForAgent(request, agentId);
        validateAccountTypeAndFrequency(request.getAccountType(), request.getFrequency());

        Account account = AccountMapper.toEntity(request);
        account.setCustomer(customer);
        account.setAgent(authenticatedAgent);
        account.setAccountType(request.getAccountType());
        account.setFrequency(request.getFrequency());
        account.setStartDate(request.getStartDate());
        account.setBalance(request.getDepositAmount());
        account.setAccountStatus(AccountStatus.ACTIVE);
        account.setCreationIdempotencyKey(creationKey);
        account.setAccountNumber("TMP" +
                UUID.randomUUID().toString().replace("-", "").substring(0, 12));

        Account savedAccount = accountRepository.saveAndFlush(account);
        savedAccount.setAccountNumber(generateAccountNumber(savedAccount.getAccountId()));
        savedAccount = accountRepository.saveAndFlush(savedAccount);

        // The opening deposit is a normal DEPOSIT transaction and therefore installment #1.
        String openingTransactionKey = "ACCOUNT_OPENING:" + creationKey;
        Transaction openingDeposit = Transaction.builder()
                .idempotencyKey(openingTransactionKey)
                .transactionNumber(null)
                .transactionAccountId(savedAccount)
                .transactionDate(request.getStartDate())
                .transactionType(TransactionType.DEPOSIT)
                .transactionAmount(request.getDepositAmount())
                .paymentMode(openingPaymentMode)
                .remarks("Initial account-opening deposit")
                .balance(savedAccount.getBalance())
                .build();

        Transaction savedTransaction = transactionRepository.saveAndFlush(openingDeposit);
        savedTransaction.setTransactionNumber(
                transactionNumberGenerator.generate(savedTransaction.getTransactionDate()));
        transactionRepository.saveAndFlush(savedTransaction);

        log.info(
                "Account {} and opening deposit {} created by Agent {} for Customer {}",
                savedAccount.getAccountNumber(),
                savedTransaction.getTransactionNumber(),
                agentId,
                customer.getCustomerId()
        );

        return toAccountResponseWithInstallmentCount(savedAccount);
    }

    // Resolves the customer only inside the authenticated agent's ownership scope
    // Customer Code is the preferred public identifier. The internal customerId fallback is retained only for older API clients during migration
    private Customer resolveCustomerForAgent(AccountRequest request, Long agentId) {
        Customer customer;

        if (request.getCustomerCode() != null && !request.getCustomerCode().isBlank()) {
            String customerCode = request.getCustomerCode().trim().toUpperCase(Locale.ROOT);
            customer = customerRepository
                    .findByCustomerCodeAndAgentIdForUpdate(customerCode, agentId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Customer not found for the provided Customer Code"));
        } else {
            // Legacy compatibility path; still ownership-scoped.
            customer = customerRepository
                    .findByCustomerIdAndAgentIdForUpdate(request.getCustomerId(), agentId)
                    .orElseThrow(() -> new ResourceNotFoundException("Customer not found"));
        }

        if (customer.getCustomerStatus() == CustomerStatus.DELETED) {
            throw new ResourceNotFoundException("Customer not found");
        }

        return customer;
    }

    private String normalizeCreationIdempotencyKey(String key) {
        if (key == null || key.isBlank()) {
            throw new BusinessException("Idempotency key is required for account creation");
        }
        String normalized = key.trim();
        if (normalized.length() > 80) {
            throw new BusinessException("Idempotency key must not exceed 80 characters");
        }
        return normalized;
    }

    private void validateSameAccountCreationRequest(
            Account existing,
            AccountRequest request,
            PaymentMode requestedPaymentMode) {

        boolean sameCustomer;
        if (request.getCustomerCode() != null && !request.getCustomerCode().isBlank()) {
            sameCustomer = existing.getCustomer().getCustomerCode()
                    .equalsIgnoreCase(request.getCustomerCode().trim());
        } else {
            // Backward compatibility for clients that still send customerId.
            sameCustomer = request.getCustomerId() != null
                    && existing.getCustomer().getCustomerId().equals(request.getCustomerId());
        }

        boolean sameRequest =
                sameCustomer
                        && existing.getAccountType() == request.getAccountType()
                        && existing.getFrequency() == request.getFrequency()
                        && existing.getDepositAmount().compareTo(request.getDepositAmount()) == 0
                        && existing.getStartDate().equals(request.getStartDate());

        if (!sameRequest) {
            throw new BusinessException(
                    "This idempotency key was already used for a different account creation request");
        }

        Transaction openingTransaction = transactionRepository
                .findByIdempotencyKey("ACCOUNT_OPENING:" + existing.getCreationIdempotencyKey())
                .orElseThrow(() -> new BusinessException(
                        "Account opening transaction is missing; contact support"));

        if (openingTransaction.getPaymentMode() != requestedPaymentMode) {
            throw new BusinessException(
                    "This idempotency key was already used for a different account creation request");
        }
    }

    private AccountResponse toAccountResponseWithInstallmentCount(Account account) {
        AccountResponse response = AccountMapper.toResponse(account);
        response.setInstallmentCount(
                transactionRepository.countByTransactionAccountId_AccountIdAndTransactionType(
                        account.getAccountId(), TransactionType.DEPOSIT));
        return response;
    }

    private Page<AccountResponse> toAccountResponsePage(Page<Account> accounts) {
        List<Long> accountIds = accounts.getContent().stream()
                .map(Account::getAccountId)
                .toList();

        Map<Long, Long> installmentCounts = new HashMap<>();
        if (!accountIds.isEmpty()) {
            transactionRepository.countInstallmentsByAccountIds(
                            accountIds, TransactionType.DEPOSIT)
                    .forEach(row -> installmentCounts.put(
                            (Long) row[0], ((Number) row[1]).longValue()));
        }

        return accounts.map(account -> {
            AccountResponse response = AccountMapper.toResponse(account);
            response.setInstallmentCount(
                    installmentCounts.getOrDefault(account.getAccountId(), 0L));
            return response;
        });
    }

    private void validatePageable(Pageable pageable) {
        if (pageable == null || pageable.getPageNumber() < 0
                || pageable.getPageSize() < 1 || pageable.getPageSize() > 100) {
            throw new BusinessException("Page must be non-negative and page size must be between 1 and 100");
        }
    }

    private String generateAccountNumber(Long accountId) {
        String candidate = "ACC" + String.format(Locale.ROOT, "%010d", accountId);

        // Avoid changing or colliding with account numbers already in use.
        if (accountRepository.existsByAccountNumber(candidate)) {
            do {
                candidate = "A" + Long.toString(accountId, 36).toUpperCase(Locale.ROOT)
                        + UUID.randomUUID().toString().replace("-", "").substring(0, 4).toUpperCase(Locale.ROOT);
            } while (accountRepository.existsByAccountNumber(candidate));
        }
        return candidate;
    }

    // Get Account By ID
    @Override
    @Transactional(readOnly = true)
    public AccountResponse getAccountById(Long accountId) {

        Long agentId = authenticatedAgentService.getAuthenticatedAgentId();

        if (accountId == null) {
            throw new BusinessException("Account ID is required");
        }

        // Find an account owned by this agent only
        Account account = accountRepository
                .findByAccountIdAndCustomer_Agent_AgentId(accountId, agentId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Account not found")
                );

        return toAccountResponseWithInstallmentCount(account);
    }

    // Get all accounts (admin listing), using database-level pagination.
    @Override
    @Transactional(readOnly = true)
    public Page<AccountResponse> getAllAccounts(Pageable pageable) {
        validatePageable(pageable);
        return toAccountResponsePage(accountRepository.findAll(pageable));
    }

    // Get accounts by agent ID (admin listing), using database-level pagination.
    @Override
    @Transactional(readOnly = true)
    public Page<AccountResponse> getAccountsByAgentId(Long agentId, Pageable pageable) {
        validatePageable(pageable);
        return toAccountResponsePage(
                accountRepository.findByCustomer_Agent_AgentId(agentId, pageable));
    }

    // Update Account
    @Override
    @Transactional
    public AccountResponse updateAccount(Long accountId, AccountRequest request) {

        Long agentId = authenticatedAgentService.getAuthenticatedAgentId();

        if (accountId == null) {
            throw new BusinessException("Account ID is required");
        }

        if (request == null
                || ((request.getCustomerCode() == null || request.getCustomerCode().isBlank())
                && request.getCustomerId() == null)) {
            throw new BusinessException("Customer Code is required");
        }

        if (request.getDepositAmount() == null
                || request.getDepositAmount().signum() <= 0) {
            throw new BusinessException("Deposit amount must be greater than zero");
        }

        if (request.getStartDate() == null) {
            throw new BusinessException("Account start date is required");
        }

        // Lock the account row before reading/updating it. Deposit operations use
        // the same row lock, so a deposit cannot race with this integrity check.
        Account account = accountRepository
                .findByAccountIdAndAgentIdForUpdate(accountId, agentId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Account not found")
                );

        // Inactive accounts are read-only.
        if (account.getAccountStatus() == AccountStatus.INACTIVE) {
            throw new BusinessException(
                    "Inactive accounts cannot be updated"
            );
        }

        // Find the requested customer only within the authenticated agent's scope.
        Customer customer = resolveCustomerForAgent(request, agentId);

        // Do not allow changing the account's customer.
        if (!account.getCustomer().getCustomerId()
                .equals(customer.getCustomerId())) {
            throw new BusinessException(
                    "An account cannot be reassigned to another customer"
            );
        }

        validateAccountTypeAndFrequency(
                request.getAccountType(),
                request.getFrequency()
        );

        boolean depositAmountChanged = account.getDepositAmount() == null
                || account.getDepositAmount().compareTo(request.getDepositAmount()) != 0;
        boolean startDateChanged = account.getStartDate() == null
                || !account.getStartDate().equals(request.getStartDate());

        // Protect the original account terms once any transaction exists.
        // This includes the opening deposit created during account creation.
        if (depositAmountChanged || startDateChanged) {
            long transactionCount = transactionRepository
                    .countByTransactionAccountId_AccountId(accountId);

            if (transactionCount > 0) {
                throw new BusinessException(
                        "Account start date and deposit amount cannot be changed after transactions have been recorded"
                );
            }
        }

        // Update only the fields already editable in the existing API.
        // Customer, account number, agent, balance and account status remain unchanged.
        account.setAccountType(request.getAccountType());
        account.setFrequency(request.getFrequency());

        if (depositAmountChanged) {
            account.setDepositAmount(request.getDepositAmount());
        }

        if (startDateChanged) {
            account.setStartDate(request.getStartDate());
        }

        // Status is optional for backward compatibility. An ACTIVE account may
        // be deactivated during this edit; an already INACTIVE account was
        // rejected above and therefore cannot be reactivated through this API.
        if (request.getAccountStatus() != null) {
            account.setAccountStatus(request.getAccountStatus());
        }

        // The transaction is atomic: if any validation fails, nothing is persisted.
        Account updatedAccount = accountRepository.save(account);

        log.info(
                "Account {} updated by Agent {}",
                accountId,
                agentId
        );

        return toAccountResponseWithInstallmentCount(updatedAccount);
    }

    // Search Account
    @Override
    @Transactional(readOnly = true)
    public Page<AccountResponse> searchAccounts(
            String filter,
            String value,
            Pageable pageable) {

        validatePageable(pageable);

        Long authenticatedAgentId =
                authenticatedAgentService.getAuthenticatedAgentId();

        if (filter == null || filter.isBlank()) {
            throw new BusinessException(
                    "Filter is required"
            );
        }

        if (value == null || value.isBlank()) {
            throw new BusinessException(
                    "Filter value is required"
            );
        }

        Specification<Account> specification =
                (root, query, criteriaBuilder) -> {

                    // The agent ID comes from the authenticated Spring Security user, NOT from the frontend.
                    Predicate ownershipPredicate =
                            criteriaBuilder.equal(
                                    root.get("agent").get("agentId"),
                                    authenticatedAgentId
                            );

                    Predicate filterPredicate;

                    switch (filter.trim().toUpperCase()) {

                        case "ACCOUNT_NUMBER":

                            filterPredicate =
                                    criteriaBuilder.equal(
                                            root.get("accountNumber"),
                                            value.trim()
                                    );

                            break;


                        case "CUSTOMER_CODE": {
                            Join<Account, Customer> customerJoin =
                                    root.join("customer", JoinType.INNER);

                            filterPredicate = criteriaBuilder.equal(
                                    criteriaBuilder.upper(customerJoin.get("customerCode")),
                                    value.trim().toUpperCase(Locale.ROOT)
                            );
                            break;
                        }

                        case "CUSTOMER_NAME": {
                            Join<Account, Customer> customerJoin =
                                    root.join("customer", JoinType.INNER);

                            String namePattern = "%" + value.trim().toLowerCase(Locale.ROOT) + "%";
                            filterPredicate = criteriaBuilder.like(
                                    criteriaBuilder.lower(customerJoin.get("name")),
                                    namePattern
                            );
                            break;
                        }

                        case "CUSTOMER_MOBILE_NUMBER": {
                            Join<Account, Customer> customerJoin =
                                    root.join("customer", JoinType.INNER);

                            filterPredicate = criteriaBuilder.equal(
                                    customerJoin.get("mobile"),
                                    value.trim()
                            );
                            break;
                        }


                        case "AMOUNT":

                            BigDecimal amount;

                            try {
                                amount =
                                        new BigDecimal(
                                                value.trim()
                                        );
                            } catch (NumberFormatException ex) {

                                throw new BusinessException(
                                        "Amount must be a valid number"
                                  );
                            }

                            filterPredicate =
                                    criteriaBuilder.equal(
                                            root.get("depositAmount"),
                                            amount
                                    );

                            break;


                        case "DATE":

                            LocalDate date;

                            try {
                                date =
                                        LocalDate.parse(
                                                value.trim()
                                        );
                            } catch (Exception ex) {

                                throw new BusinessException(
                                        "Date must be in yyyy-MM-dd format"
                                );
                            }

                            filterPredicate =
                                    criteriaBuilder.equal(
                                            root.get("startDate"),
                                            date
                                    );

                            break;


                        case "PAYMENT_MODE":

                            PaymentMode paymentMode;

                            try {
                                // FIX: Added Locale.ROOT
                                paymentMode =
                                        PaymentMode.valueOf(
                                                value.trim().toUpperCase(Locale.ROOT)
                                        );
                            } catch (IllegalArgumentException ex) {

                                throw new BusinessException(
                                        "Invalid payment mode"
                                );
                            }

                            // FIX: Use EXISTS subquery for performance
                            jakarta.persistence.criteria.Subquery<Long> subquery = query.subquery(Long.class);
                            jakarta.persistence.criteria.Root<Transaction> txRoot = subquery.from(Transaction.class);

                            subquery.select(txRoot.get("transactionId"))
                                    .where(
                                            criteriaBuilder.equal(txRoot.get("transactionAccountId").get("accountId"), root.get("accountId")),
                                            criteriaBuilder.equal(txRoot.get("paymentMode"), paymentMode)
                                    );

                            filterPredicate = criteriaBuilder.exists(subquery);

                            break;

                        case "ACCOUNT_STATUS":

                            try {
                                filterPredicate = criteriaBuilder.equal(
                                        root.get("accountStatus"),
                                        AccountStatus.valueOf(
                                                value.trim().toUpperCase(Locale.ROOT) // ✅ FIX
                                        )
                                );
                            } catch (IllegalArgumentException ex) {
                                throw new BusinessException(
                                        "Invalid account status"
                                );
                            }

                            break;

                        case "ACCOUNT_TYPE":

                            try {
                                filterPredicate = criteriaBuilder.equal(
                                        root.get("accountType"),
                                        AccountType.valueOf(
                                                value.trim().toUpperCase(Locale.ROOT) // ✅ FIX
                                        )
                                );
                            } catch (IllegalArgumentException ex) {
                                throw new BusinessException(
                                        "Invalid account type"
                                );
                            }

                            break;


                        case "BALANCE":

                            BigDecimal balance;

                            try {
                                balance =
                                        new BigDecimal(
                                                value.trim()
                                        );
                            } catch (NumberFormatException ex) {

                                throw new BusinessException(
                                        "Balance must be a valid number"
                                );
                            }

                            filterPredicate =
                                    criteriaBuilder.equal(
                                            root.get("balance"),
                                            balance
                                    );

                            break;


                        default:

                            throw new BusinessException(
                                    "Unsupported account filter: "
                                            + filter
                            );
                    }

                    return criteriaBuilder.and(
                            ownershipPredicate,
                            filterPredicate
                    );
                };

        return toAccountResponsePage(
                accountRepository.findAll(specification, pageable));
    }



    // Validate Customer Ownership
    private void validateCustomerOwnership(
            Customer customer,
            Long authenticatedAgentId) {

        if (customer.getAgent() == null) {
            throw new AccessDeniedException(
                    "Customer is not assigned to an agent"
            );
        }

        Long customerAgentId = customer.getAgent().getAgentId();

        if (!authenticatedAgentId.equals(customerAgentId)) {
            log.warn(
                    "Agent {} attempted to access Customer {} owned by Agent {}",
                    authenticatedAgentId,
                    customer.getCustomerId(),
                    customerAgentId
            );

            throw new AccessDeniedException(
                    "You are not authorized to access this customer"
            );
        }
    }

    // Validate Account Type and Frequency
    private void validateAccountTypeAndFrequency(
            AccountType accountType,
            Frequency frequency) {

        if (accountType == null || frequency == null) {
            throw new BusinessException(
                    "Account type and frequency are required"
            );
        }

        if (accountType == AccountType.DAILY_SAVING
                && frequency != Frequency.DAILY) {
            throw new BusinessException(
                    "Daily Saving accounts must have DAILY frequency"
            );
        }

        if (accountType == AccountType.MONTHLY_SAVING
                && frequency != Frequency.MONTHLY) {
            throw new BusinessException(
                    "Monthly Saving accounts must have MONTHLY frequency"
            );
        }
    }
}
