package com.postoffice.agent.service.serviceImpl;

import com.postoffice.agent.exception.ConflictException;
import com.postoffice.agent.repository.AdminRepository;
import com.postoffice.agent.repository.AgentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Enforces one username namespace across the Admin and Agent tables.
 * The MySQL named lock serializes all application username writes until
 * the surrounding Spring transaction has committed or rolled back.
 */
@Slf4j
@Service
public class UsernameUniquenessService {

    private static final String GLOBAL_USERNAME_LOCK =
            "post_office_global_username";
    private static final int LOCK_WAIT_SECONDS = 15;

    private final JdbcTemplate jdbcTemplate;
    private final AdminRepository adminRepository;
    private final AgentRepository agentRepository;

    public UsernameUniquenessService(
            JdbcTemplate jdbcTemplate,
            AdminRepository adminRepository,
            AgentRepository agentRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.adminRepository = adminRepository;
        this.agentRepository = agentRepository;
    }

    /** Must be called before any repository read in the write transaction. */
    public void acquireGlobalUsernameLock() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException(
                    "Global username validation must run inside an active transaction.");
        }

        Integer acquired = jdbcTemplate.queryForObject(
                "SELECT GET_LOCK(?, ?)",
                Integer.class,
                GLOBAL_USERNAME_LOCK,
                LOCK_WAIT_SECONDS
        );

        if (!Integer.valueOf(1).equals(acquired)) {
            throw new ConflictException(
                    "Username changes are currently being processed. Please try again.");
        }

        // MySQL named locks are session-scoped, not transaction-scoped.
        // Release only after the transaction has completed.
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        try {
                            Integer released = jdbcTemplate.queryForObject(
                                    "SELECT RELEASE_LOCK(?)",
                                    Integer.class,
                                    GLOBAL_USERNAME_LOCK
                            );
                            if (!Integer.valueOf(1).equals(released)) {
                                log.error("Global username lock release returned: {}", released);
                            }
                        } catch (Exception exception) {
                            log.error("Could not release global username lock", exception);
                        }
                    }
                }
        );
    }

    public void validateAdminUsername(String username, Long currentAdminId) {
        boolean adminExists = currentAdminId == null
                ? adminRepository.existsByUsername(username)
                : adminRepository.existsByUsernameAndAdminIdNot(username, currentAdminId);

        boolean agentExists = agentRepository.existsByAgentUsername(username);

        if (adminExists || agentExists) {
            throw duplicateUsername(username);
        }
    }

    public void validateAgentUsername(String username, Long currentAgentId) {
        boolean adminExists = adminRepository.existsByUsername(username);

        boolean agentExists = currentAgentId == null
                ? agentRepository.existsByAgentUsername(username)
                : agentRepository.existsByAgentUsernameAndAgentIdNot(username, currentAgentId);

        if (adminExists || agentExists) {
            throw duplicateUsername(username);
        }
    }

    private ConflictException duplicateUsername(String username) {
        return new ConflictException(
                "Username '" + username + "' is already assigned to another Admin or Agent.");
    }
}
