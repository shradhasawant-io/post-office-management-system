package com.postoffice.agent.service.serviceImpl;

import com.postoffice.agent.dto.dashboard.DashboardResponse;
import com.postoffice.agent.entity.Agent;
import com.postoffice.agent.enums.CustomerStatus;
import com.postoffice.agent.enums.TransactionType;
import com.postoffice.agent.repository.AccountRepository;
import com.postoffice.agent.repository.AgentRepository;
import com.postoffice.agent.repository.CustomerRepository;
import com.postoffice.agent.repository.TransactionRepository;
import com.postoffice.agent.service.DashboardService;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

@Service
public class DashboardServiceImpl implements DashboardService {

    private final CustomerRepository customerRepository;
    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final AgentRepository agentRepository;

    public DashboardServiceImpl(CustomerRepository customerRepository, AccountRepository accountRepository, TransactionRepository transactionRepository, AgentRepository agentRepository) {

        this.customerRepository = customerRepository;
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.agentRepository = agentRepository;
    }


    @Override
    @Transactional(readOnly = true)
    public DashboardResponse getAdminDashboard() {
        LocalDate today = LocalDate.now();
        LocalDate firstDayOfMonth = today.withDayOfMonth(1);
        LocalDate firstDayOfNextMonth = firstDayOfMonth.plusMonths(1);

        // Admin sees system-wide data (excluding deleted)
        return DashboardResponse.builder()
                .totalCustomers(customerRepository.countByCustomerStatusNot(CustomerStatus.DELETED))
                .totalAccounts(accountRepository.countByCustomerStatusNot(CustomerStatus.DELETED))
                .todayDeposits(transactionRepository.sumAmountGlobal(TransactionType.DEPOSIT, today, CustomerStatus.DELETED))
                .monthlyDeposits(transactionRepository.sumAmountRangeGlobal(TransactionType.DEPOSIT, firstDayOfMonth, firstDayOfNextMonth, CustomerStatus.DELETED))
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public DashboardResponse getAgentDashboard() {
        Long agentId = getCurrentAgentId();

        LocalDate today = LocalDate.now();
        LocalDate firstDayOfMonth = today.withDayOfMonth(1);
        LocalDate firstDayOfNextMonth = firstDayOfMonth.plusMonths(1);

        // Agent sees only their data (excluding deleted)
        return DashboardResponse.builder()
                .totalCustomers(customerRepository.countByAgent_AgentIdAndCustomerStatusNot(agentId, CustomerStatus.DELETED))
                .totalAccounts(accountRepository.countByAgentIdAndCustomerStatusNot(agentId, CustomerStatus.DELETED))
                .todayDeposits(transactionRepository.sumAmountForAgent(TransactionType.DEPOSIT, today, agentId, CustomerStatus.DELETED))
                .monthlyDeposits(transactionRepository.sumAmountRangeForAgent(TransactionType.DEPOSIT, firstDayOfMonth, firstDayOfNextMonth, agentId, CustomerStatus.DELETED))
                .build();
    }

    private Long getCurrentAgentId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !authentication.isAuthenticated() || authentication instanceof AnonymousAuthenticationToken) {
            throw new RuntimeException("User is not authenticated.");
        }

        String username = authentication.getName();

        // FIXED: Using findByAgentUsername instead of findByUsername
        Agent agent = agentRepository.findByAgentUsername(username)
                .orElseThrow(() -> new RuntimeException("Agent not found with username: " + username));

        return agent.getAgentId();
    }
}