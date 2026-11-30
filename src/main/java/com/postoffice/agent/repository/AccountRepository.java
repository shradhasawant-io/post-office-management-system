package com.postoffice.agent.repository;

import com.postoffice.agent.entity.Account;
import com.postoffice.agent.enums.CustomerStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long>, JpaSpecificationExecutor<Account> {

    @Query("""
        SELECT a FROM Account a
        JOIN a.customer c
        WHERE a.accountId = :accountId AND c.agent.agentId = :agentId AND c.customerStatus <> 'DELETED'
        """)
    Optional<Account> findByAccountIdAndCustomer_Agent_AgentId(
            @Param("accountId") Long accountId,
            @Param("agentId") Long agentId
    );

    // Exclude deleted customers
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a
            FROM Account a
            JOIN a.customer c
            WHERE a.accountId = :accountId
              AND c.agent.agentId = :agentId
              AND c.customerStatus <> 'DELETED'
            """)
    Optional<Account> findByAccountIdAndAgentIdForUpdate(
            @Param("accountId") Long accountId,
            @Param("agentId") Long agentId
    );

    boolean existsByAccountNumber(String accountNumber);

    Optional<Account> findByCreationIdempotencyKey(String creationIdempotencyKey);

    // Exclude deleted customers
    @Query("""
        SELECT a FROM Account a
        JOIN a.customer c
        WHERE a.accountNumber = :accountNumber AND c.agent.agentId = :agentId AND c.customerStatus <> 'DELETED'
        """)
    Optional<Account> findByAccountNumberAndCustomer_Agent_AgentId(
            @Param("accountNumber") String accountNumber,
            @Param("agentId") Long agentId
    );

    // Exclude deleted customers
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a
            FROM Account a
            JOIN a.customer c
            WHERE a.accountNumber = :accountNumber
              AND c.agent.agentId = :agentId
              AND c.customerStatus <> 'DELETED'
            """)
    Optional<Account> findByAccountNumberAndAgentIdForUpdate(
            @Param("accountNumber") String accountNumber,
            @Param("agentId") Long agentId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.accountId = :accountId")
    Optional<Account> findByIdForUpdate(@Param("accountId") Long accountId);

    // Exclude deleted customers
    @Query("""
        SELECT a FROM Account a
        JOIN a.customer c
        WHERE c.agent.agentId = :agentId AND c.customerStatus <> 'DELETED'
        """)
    List<Account> findByCustomer_Agent_AgentId(@Param("agentId") Long agentId);

    // Exclude deleted customers
    @Query("""
        SELECT a FROM Account a
        JOIN a.customer c
        WHERE c.agent.agentId = :agentId AND c.customerStatus <> 'DELETED'
        """)
    Page<Account> findByCustomer_Agent_AgentId(@Param("agentId") Long agentId, Pageable pageable);

    List<Account> findByCustomer_CustomerId(Long customerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a
            FROM Account a
            WHERE a.customer.customerId = :customerId
            ORDER BY a.accountId
            """)
    List<Account> findByCustomer_CustomerIdForUpdate(
            @Param("customerId") Long customerId
    );

    // For Admin
    @Query("SELECT COUNT(a) FROM Account a WHERE a.customer.customerStatus <> :status")
    long countByCustomerStatusNot(@Param("status") CustomerStatus status);

    // For Agent
    @Query("SELECT COUNT(a) FROM Account a WHERE a.customer.agent.agentId = :agentId AND a.customer.customerStatus <> :status")
    long countByAgentIdAndCustomerStatusNot(@Param("agentId") Long agentId, @Param("status") CustomerStatus status);
}