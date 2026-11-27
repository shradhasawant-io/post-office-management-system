
package com.postoffice.agent.repository;

import com.postoffice.agent.entity.Transaction;
import com.postoffice.agent.enums.AccountStatus;
import com.postoffice.agent.enums.PaymentMode;
import com.postoffice.agent.enums.TransactionStatus;
import com.postoffice.agent.enums.TransactionType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    Optional<Transaction> findByIdempotencyKey(String idempotencyKey);


    // Count transactions by account ID and status
    long countByTransactionAccountId_AccountIdAndTransactionStatus(
            Long accountId,
            TransactionStatus transactionStatus
    );


    // Count transactions by account ID and transaction type
    long countByTransactionAccountId_AccountIdAndTransactionType(
            Long accountId,
            TransactionType transactionType
    );


    // Count all transactions belonging to an account
    long countByTransactionAccountId_AccountId(Long accountId);


    // Count transactions up to a particular transaction ID
    long countByTransactionAccountId_AccountIdAndTransactionTypeAndTransactionIdLessThanEqual(
            Long accountId,
            TransactionType transactionType,
            Long transactionId
    );


    // Load transaction history only for active accounts
    List<Transaction>
    findByTransactionAccountId_AccountIdAndTransactionAccountId_AccountStatusOrderByTransactionIdAsc(
            Long accountId,
            AccountStatus accountStatus
    );




    // Calculate the total amount for a transaction type on a specific date
    @Query("""
        SELECT COALESCE(SUM(t.transactionAmount), 0)
        FROM Transaction t
        JOIN t.transactionAccountId a
        WHERE t.transactionType = :transactionType
          AND t.transactionDate = :date
          AND t.transactionStatus = com.postoffice.agent.enums.TransactionStatus.ACTIVE
          AND a.accountStatus = com.postoffice.agent.enums.AccountStatus.ACTIVE
        """)
    BigDecimal sumAmountByTypeAndDate(
            @Param("transactionType") TransactionType transactionType,
            @Param("date") LocalDate date
    );


    // Calculate the total amount between two dates
    @Query("""
        SELECT COALESCE(SUM(t.transactionAmount), 0)
        FROM Transaction t
        JOIN t.transactionAccountId a
        WHERE t.transactionType = :transactionType
          AND t.transactionDate >= :startDate
          AND t.transactionDate < :endDate
          AND t.transactionStatus = com.postoffice.agent.enums.TransactionStatus.ACTIVE
          AND a.accountStatus = com.postoffice.agent.enums.AccountStatus.ACTIVE
        """)
    BigDecimal sumAmountByTypeAndDateRange(
            @Param("transactionType") TransactionType transactionType,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );


    // Retrieve deposits between two dates for active accounts
    @Query("""
        SELECT t
        FROM Transaction t
        JOIN t.transactionAccountId a
        WHERE t.transactionType = :type
          AND t.transactionDate >= :startDate
          AND t.transactionDate < :endDate
          AND t.transactionStatus = com.postoffice.agent.enums.TransactionStatus.ACTIVE
          AND a.accountStatus = com.postoffice.agent.enums.AccountStatus.ACTIVE
        ORDER BY t.transactionDate DESC, t.createdAt DESC
        """)
    List<Transaction> findDepositsInDateRange(
            @Param("type") TransactionType type,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );


    // Retrieve deposits between two dates for a specific agent
    // Only active accounts are included
    @Query("""
        SELECT t
        FROM Transaction t
        JOIN t.transactionAccountId a
        JOIN a.customer c
        JOIN c.agent agent
        WHERE t.transactionType = :type
          AND t.transactionDate >= :startDate
          AND t.transactionDate < :endDate
          AND t.transactionStatus = com.postoffice.agent.enums.TransactionStatus.ACTIVE
          AND a.accountStatus = com.postoffice.agent.enums.AccountStatus.ACTIVE
          AND agent.agentId = :agentId
        ORDER BY t.transactionDate DESC, t.createdAt DESC
        """)
    List<Transaction> findDepositsInDateRangeForAgent(
            @Param("type") TransactionType type,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("agentId") Long agentId
    );


    // Search deposits for an authenticated agent
    // Inactive accounts are excluded
    @Query("""
        SELECT t
        FROM Transaction t
        JOIN t.transactionAccountId a
        JOIN a.customer c
        WHERE t.transactionType = :type
          AND c.agent.agentId = :agentId
          AND t.transactionStatus = com.postoffice.agent.enums.TransactionStatus.ACTIVE
          AND a.accountStatus = com.postoffice.agent.enums.AccountStatus.ACTIVE

          AND (
                :accountNumber IS NULL
                OR LOWER(a.accountNumber) LIKE LOWER(CONCAT('%', :accountNumber, '%'))
              )

          AND (
                :startDate IS NULL
                OR t.transactionDate >= :startDate
              )

          AND (
                :endDate IS NULL
                OR t.transactionDate <= :endDate
              )

          AND (
                :amount IS NULL
                OR t.transactionAmount = :amount
              )

          AND (
                :paymentMode IS NULL
                OR t.paymentMode = :paymentMode
              )

        ORDER BY t.transactionDate DESC, t.createdAt DESC
        """)
    List<Transaction> searchDepositsForAgent(
            @Param("type") TransactionType type,
            @Param("agentId") Long agentId,
            @Param("accountNumber") String accountNumber,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("amount") BigDecimal amount,
            @Param("paymentMode") PaymentMode paymentMode
    );


    // Retrieve all transactions belonging to an account
    // Retained for internal operations and backward compatibility
    List<Transaction> findByTransactionAccountId_AccountId(Long accountId);


    // Retrieve transactions for multiple accounts
    // Required for account deactivation and historical transaction updates
    List<Transaction> findByTransactionAccountId_AccountIdIn(List<Long> accountIds);


    // Retrieve transactions belonging to an agent
    // Retained for internal operations
    List<Transaction> findByTransactionAccountId_Customer_Agent_AgentId(Long agentId);

}
