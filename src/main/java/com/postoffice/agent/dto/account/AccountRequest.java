package com.postoffice.agent.dto.account;

import com.postoffice.agent.enums.AccountType;
import com.postoffice.agent.enums.AccountStatus;
import com.postoffice.agent.enums.Frequency;
import com.postoffice.agent.enums.PaymentMode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AccountRequest {

    private String customerCode;

    // @deprecated Kept temporarily for backward compatibility with existing API clients
    // New account creation requests should send customerCode
    @Deprecated
    @Positive(message = "Customer ID must be greater than zero")
    private Long customerId;

    private String accountNumber;

    private String idempotencyKey;

    private PaymentMode paymentMode;

    @NotNull(message = "Account type is required")
    private AccountType accountType;

    @NotNull(message = "Deposit amount is required")
    @DecimalMin(value = "0.00", inclusive = false, message = "Deposit amount must be greater than zero")
    @Digits(integer = 13, fraction = 2, message = "Deposit amount must have at most 13 integer digits and 2 decimal places")
    private BigDecimal depositAmount;

    @NotNull(message = "Frequency is required")
    private Frequency frequency;

    @NotNull(message = "Account start date is required")
    private LocalDate startDate;

    @NotNull(message = "Account end date must be after start date")
    private  LocalDate endDate;

    // Optional on update for backward compatibility with existing API clients.
    private AccountStatus accountStatus;



}
