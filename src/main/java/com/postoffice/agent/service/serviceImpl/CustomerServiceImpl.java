package com.postoffice.agent.service.serviceImpl;

import com.postoffice.agent.dto.customer.CustomerRequest;
import com.postoffice.agent.dto.customer.CustomerResponse;
import com.postoffice.agent.entity.Account;
import com.postoffice.agent.entity.Agent;
import com.postoffice.agent.entity.Customer;
import com.postoffice.agent.enums.CustomerStatus;
import com.postoffice.agent.exception.BusinessException;
import com.postoffice.agent.exception.ResourceNotFoundException;
import com.postoffice.agent.mapper.CustomerMapper;
import com.postoffice.agent.repository.AccountRepository;
import com.postoffice.agent.repository.AgentRepository;
import com.postoffice.agent.repository.CustomerRepository;
import com.postoffice.agent.repository.TransactionRepository;
import com.postoffice.agent.security.AuthenticatedAgentService;
import com.postoffice.agent.service.CustomerService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class CustomerServiceImpl implements CustomerService {

    private final CustomerRepository customerRepository;
    private final AuthenticatedAgentService authenticatedAgentService;
    private final AgentRepository agentRepository;
    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;

    public CustomerServiceImpl(
            CustomerRepository customerRepository,
            AuthenticatedAgentService authenticatedAgentService,
            AgentRepository agentRepository,
            AccountRepository accountRepository,
            TransactionRepository transactionRepository) {

        this.customerRepository = customerRepository;
        this.authenticatedAgentService = authenticatedAgentService;
        this.agentRepository = agentRepository;
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
    }

    @Override
    @Transactional
    public CustomerResponse createCustomer(CustomerRequest request) {

        Long authenticatedAgentId =
                authenticatedAgentService.getAuthenticatedAgentId();

        Agent agent = agentRepository.findById(authenticatedAgentId)
                .orElseThrow(() ->
                        new RuntimeException("Authenticated agent not found"));

        Customer customer = CustomerMapper.toEntity(request);
        customer.setAgent(agent);

        // Automatic Customer Code Generation
        customer.setCustomerCode("TMP" +
                UUID.randomUUID().toString().replace("-", "").substring(0, 12));

        Customer savedCustomer = customerRepository.saveAndFlush(customer);

        String customerCode = generateCustomerCode(savedCustomer.getCustomerId());
        savedCustomer.setCustomerCode(customerCode);

        Customer finalCustomer = customerRepository.saveAndFlush(savedCustomer);
        return CustomerMapper.toResponse(finalCustomer);

    }


    private String generateCustomerCode(Long customerId) {
        String candidate = "CID" + String.format(Locale.ROOT, "%08d", customerId);

        // Preserve existing customer codes if an older record already uses the preferred ID-based format.
        if (customerRepository.existsByCustomerCode(candidate)) {
            do {
                candidate = "CID" + Long.toString(customerId, 36).toUpperCase(Locale.ROOT)
                        + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase(Locale.ROOT);
            } while (customerRepository.existsByCustomerCode(candidate));
        }
        return candidate;
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerResponse getCustomerById(Long customerId) {

        Long agentId = authenticatedAgentService.getAuthenticatedAgentId();

        // Change AccessDeniedException to ResourceNotFoundException
        Customer customer = customerRepository
                .findByCustomerIdAndAgent_AgentId(customerId, agentId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Customer not found")
                );

        // Kept your check for soft-deleted customers (also 404)
        if (customer.getCustomerStatus() == CustomerStatus.DELETED) {
            throw new ResourceNotFoundException("Customer not found");
        }

        return CustomerMapper.toResponse(customer);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CustomerResponse> getAllCustomers(Pageable pageable) {
        validatePageable(pageable);
        return customerRepository
                .findByCustomerStatusNot(CustomerStatus.DELETED, pageable)
                .map(CustomerMapper::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CustomerResponse> getCustomersByAgentId(Long agentId, Pageable pageable) {
        validatePageable(pageable);
        return customerRepository
                .findByAgent_AgentIdAndCustomerStatusNot(
                        agentId, CustomerStatus.DELETED, pageable)
                .map(CustomerMapper::toResponse);
    }

    @Override
    @Transactional
    public CustomerResponse updateCustomer(
            Long customerId,
            CustomerRequest request) {

        Long agentId =
                authenticatedAgentService.getAuthenticatedAgentId();

        Customer existingCustomer =
                customerRepository
                        .findByCustomerIdAndAgent_AgentId(
                                customerId,
                                agentId
                        )
                        .orElseThrow(() ->
                                new AccessDeniedException(
                                        "Customer does not belong to the authenticated agent"
                                ));

        if (existingCustomer.getCustomerStatus() == CustomerStatus.DELETED) {
            throw new ResourceNotFoundException("Customer not found");
        }

        existingCustomer.setName(request.getName());
        existingCustomer.setFatherName(request.getFatherName());
        existingCustomer.setEmail(request.getEmail());
        existingCustomer.setMobile(request.getMobile());
        existingCustomer.setDob(request.getDob());
        existingCustomer.setGender(request.getGender());
        existingCustomer.setAddress(request.getAddress());
        existingCustomer.setCity(request.getCity());
        existingCustomer.setState(request.getState());
        existingCustomer.setPinCode(request.getPinCode());
        existingCustomer.setAadharNumber(request.getAadhaar());
        existingCustomer.setPan(request.getPan());

        Customer updatedCustomer =
                customerRepository.save(existingCustomer);

        return CustomerMapper.toResponse(updatedCustomer);
    }


    // SEARCH CUSTOMERS
    @Override
    @Transactional(readOnly = true)
    public Page<CustomerResponse> searchCustomers(String keyword, Pageable pageable) {
        validatePageable(pageable);
        Long agentId = authenticatedAgentService.getAuthenticatedAgentId();

        String rawKeyword = keyword == null ? "" : keyword.trim();

        // Escape SQL wildcard characters to prevent full-table scans
        String safeKeyword = rawKeyword
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");

        return customerRepository.searchCustomersByAgent(
                        safeKeyword, agentId, CustomerStatus.DELETED, pageable)
                .map(CustomerMapper::toResponse);
    }


    private void validatePageable(Pageable pageable) {
        if (pageable == null || pageable.getPageNumber() < 0
                || pageable.getPageSize() < 1 || pageable.getPageSize() > 100) {
            throw new BusinessException("Page must be non-negative and page size must be between 1 and 100");
        }
    }

    /**
     * Permanently deletes a customer and all account/transaction records
     * belonging to that customer. The customer and account row locks serialize
     * this operation with account creation and financial transactions.
     */
    @Override
    @Transactional
    public void deleteCustomer(Long customerId) {

        if (customerId == null) {
            throw new BusinessException("Customer ID is required");
        }

        Long agentId = authenticatedAgentService.getAuthenticatedAgentId();

        // Ownership is enforced in the locking query itself.
        Customer customer = customerRepository
                .findByCustomerIdAndAgentIdForUpdate(customerId, agentId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found"));

        // Lock all account rows in a stable order. Deposit/transaction
        // operations use the same account locks before changing balances.
        List<Account> linkedAccounts =
                accountRepository.findByCustomer_CustomerIdForUpdate(customerId);

        if (!linkedAccounts.isEmpty()) {
            List<Long> accountIds = linkedAccounts.stream()
                    .map(Account::getAccountId)
                    .toList();

            // 1. Delete transactions first because Transaction.account_id
            // references Account.account_id.
            transactionRepository.deleteByTransactionAccountId_AccountIdIn(accountIds);

            // 2. Delete accounts after their transactions have been removed.
            accountRepository.deleteAll(linkedAccounts);
            accountRepository.flush();
        }

        // 3. Delete the customer after all Customer-referencing accounts
        // have been physically removed.
        customerRepository.delete(customer);
        customerRepository.flush();
    }

}