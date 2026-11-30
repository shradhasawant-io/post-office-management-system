package com.postoffice.agent.repository;

import com.postoffice.agent.entity.Transaction;
import com.postoffice.agent.enums.CustomerStatus;
import com.postoffice.agent.enums.PaymentMode;
import com.postoffice.agent.enums.TransactionType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    Optional<Transaction> findByIdempotencyKey(String idempotencyKey);

        // Exclude deleted customers
        @Query("""
        SELECT t FROM Transaction t
        JOIN t.transactionAccountId a
        JOIN a.customer c
        WHERE a.accountId = :accountId AND c.customerStatus <> 'DELETED'
        """)
        Page<Transaction> findByTransactionAccountId_AccountId(
                @Param("accountId") Long accountId, Pageable pageable);

        // Exclude deleted customers
        @Query("""
        SELECT t FROM Transaction t
        JOIN t.transactionAccountId a
        JOIN a.customer c
        WHERE c.agent.agentId = :agentId AND c.customerStatus <> 'DELETED'
        """)
        Page<Transaction> findByTransactionAccountId_Customer_Agent_AgentId(
                @Param("agentId") Long agentId, Pageable pageable);

        @Query("""
        SELECT t.transactionAccountId.accountId, COUNT(t)
        FROM Transaction t
        WHERE t.transactionAccountId.accountId IN :accountIds
          AND t.transactionType = :transactionType
        GROUP BY t.transactionAccountId.accountId
        """)
        List<Object[]> countInstallmentsByAccountIds(
                @Param("accountIds") List<Long> accountIds,
                @Param("transactionType") TransactionType transactionType
        );

        @Query("""
        SELECT currentTransaction.transactionId, COUNT(previousTransaction)
        FROM Transaction currentTransaction
        JOIN Transaction previousTransaction
          ON previousTransaction.transactionAccountId.accountId = currentTransaction.transactionAccountId.accountId
         AND previousTransaction.transactionType = :transactionType
         AND previousTransaction.transactionId <= currentTransaction.transactionId
        WHERE currentTransaction.transactionId IN :transactionIds
          AND currentTransaction.transactionType = :transactionType
        GROUP BY currentTransaction.transactionId
        """)
        List<Object[]> countInstallmentsByTransactionIds(
                @Param("transactionIds") List<Long> transactionIds,
                @Param("transactionType") TransactionType transactionType
        );

        long countByTransactionAccountId_AccountIdAndTransactionType(
                Long accountId,
                TransactionType transactionType
        );

        long countByTransactionAccountId_AccountIdAndTransactionTypeAndTransactionIdLessThanEqual(
                Long accountId,
                TransactionType transactionType,
                Long transactionId
        );

        List<Transaction> findByTransactionAccountId_AccountIdOrderByTransactionIdAsc(
                Long accountId
        );

        @Query("""
       SELECT COALESCE(SUM(t.transactionAmount), 0)
       FROM Transaction t
       WHERE t.transactionType = :transactionType
       AND t.transactionDate = :date
       """)
        BigDecimal sumAmountByTypeAndDate(
                @Param("transactionType") TransactionType transactionType,
                @Param("date") LocalDate date
        );

        @Query("""
       SELECT COALESCE(SUM(t.transactionAmount), 0)
       FROM Transaction t
       WHERE t.transactionType = :transactionType
       AND t.transactionDate >= :startDate
       AND t.transactionDate < :endDate
       """)
        BigDecimal sumAmountByTypeAndDateRange(
                @Param("transactionType") TransactionType transactionType,
                @Param("startDate") LocalDate startDate,
                @Param("endDate") LocalDate endDate
        );

        // Exclude deleted customers
        @Query("""
       SELECT t
       FROM Transaction t
       JOIN t.transactionAccountId a
       JOIN a.customer c
       WHERE t.transactionType = :type
         AND t.transactionDate >= :startDate
         AND t.transactionDate < :endDate
         AND c.customerStatus <> 'DELETED'
       ORDER BY t.transactionDate DESC, t.createdAt DESC
       """)
        List<Transaction> findDepositsInDateRange(
                @Param("type") TransactionType type,
                @Param("startDate") LocalDate startDate,
                @Param("endDate") LocalDate endDate
        );

        // Exclude deleted customers
        @Query("""
    SELECT t
    FROM Transaction t
    JOIN t.transactionAccountId a
    JOIN a.customer c
    JOIN c.agent agent
    WHERE t.transactionType = :type
      AND t.transactionDate >= :startDate
      AND t.transactionDate < :endDate
      AND agent.agentId = :agentId
      AND c.customerStatus <> 'DELETED'
    ORDER BY t.transactionDate DESC, t.createdAt DESC
    """)
        List<Transaction> findDepositsInDateRangeForAgent(
                @Param("type") TransactionType type,
                @Param("startDate") LocalDate startDate,
                @Param("endDate") LocalDate endDate,
                @Param("agentId") Long agentId
        );

        // Exclude deleted customers
        @Query("""
    SELECT t
    FROM Transaction t
    JOIN t.transactionAccountId a
    JOIN a.customer c
    WHERE t.transactionType = :type
      AND c.agent.agentId = :agentId
      AND c.customerStatus <> 'DELETED'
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

        long countByTransactionAccountId_AccountId(Long accountId);

        List<Transaction> findByTransactionAccountId_AccountId(Long accountId);

        @Modifying(flushAutomatically = true)
        @Query("""
        DELETE FROM Transaction t
        WHERE t.transactionAccountId.accountId IN :accountIds
        """)
        int deleteByTransactionAccountId_AccountIdIn(
                @Param("accountIds") List<Long> accountIds
        );

        // Exclude deleted customers
        @Query("""
        SELECT t FROM Transaction t
        JOIN t.transactionAccountId a
        JOIN a.customer c
        WHERE c.agent.agentId = :agentId AND c.customerStatus <> 'DELETED'
        """)
        List<Transaction> findByTransactionAccountId_Customer_Agent_AgentId(@Param("agentId") Long agentId);
    // =====================================================================
    // --- FIXED DASHBOARD QUERIES (Using exact Entity field names) ---
    // =====================================================================

    // --- FOR ADMIN ---
    @Query("SELECT COALESCE(SUM(t.transactionAmount), 0) FROM Transaction t " +
            "WHERE t.transactionType = :type AND t.transactionDate = :date AND t.transactionAccountId.customer.customerStatus <> :deletedStatus")
    BigDecimal sumAmountGlobal(@Param("type") TransactionType type, @Param("date") LocalDate date, @Param("deletedStatus") CustomerStatus deletedStatus);

    @Query("SELECT COALESCE(SUM(t.transactionAmount), 0) FROM Transaction t " +
            "WHERE t.transactionType = :type AND t.transactionDate >= :from AND t.transactionDate < :to AND t.transactionAccountId.customer.customerStatus <> :deletedStatus")
    BigDecimal sumAmountRangeGlobal(@Param("type") TransactionType type, @Param("from") LocalDate from, @Param("to") LocalDate to, @Param("deletedStatus") CustomerStatus deletedStatus);


    @Query("SELECT COALESCE(SUM(t.transactionAmount), 0) FROM Transaction t " +
            "WHERE t.transactionType = :type AND t.transactionDate = :date AND t.transactionAccountId.customer.agent.agentId = :agentId AND t.transactionAccountId.customer.customerStatus <> :deletedStatus")
    BigDecimal sumAmountForAgent(@Param("type") TransactionType type, @Param("date") LocalDate date, @Param("agentId") Long agentId, @Param("deletedStatus") CustomerStatus deletedStatus);

    @Query("SELECT COALESCE(SUM(t.transactionAmount), 0) FROM Transaction t " +
            "WHERE t.transactionType = :type AND t.transactionDate >= :from AND t.transactionDate < :to AND t.transactionAccountId.customer.agent.agentId = :agentId AND t.transactionAccountId.customer.customerStatus <> :deletedStatus")
    BigDecimal sumAmountRangeForAgent(@Param("type") TransactionType type, @Param("from") LocalDate from, @Param("to") LocalDate to, @Param("agentId") Long agentId, @Param("deletedStatus") CustomerStatus deletedStatus);

}