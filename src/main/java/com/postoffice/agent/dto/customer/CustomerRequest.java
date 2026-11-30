package com.postoffice.agent.dto.customer;

import com.postoffice.agent.entity.Agent;
import com.postoffice.agent.enums.Gender;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
public class CustomerRequest {

    @NotBlank(message = "Customer name is required")
    private String name;

    @NotBlank(message = "Father name is required")
    private String fatherName;

    @NotBlank(message = "Mobile number is required")
    @Pattern(regexp = "^[6-9]\\d{9}$",
            message = "Mobile number must be a valid 10-digit number")
    private String mobile;

    @NotNull(message = "Date of birth is required")
    @Past(message = "Date of birth must be in the past")
    private LocalDate dob;


    private Gender gender;

    @NotBlank(message = "Address is required")
    private String address;

    @NotBlank(message = "City is required")
    private String city;

    @NotBlank(message = "State is required")
    private String state;

    @NotBlank(message = "PIN code is required")
    @Pattern(regexp = "^[1-9][0-9]{5}$",
            message = "PIN code must be a valid 6-digit number")
    private String pinCode;

    @Email(message = "Please enter a valid email address")
    private String email;

    @Pattern(regexp = "^[0-9]{12}$",
            message = "Aadhaar must contain exactly 12 digits")
    private String aadhaar;

    @Pattern(regexp = "^[A-Z]{5}[0-9]{4}[A-Z]$",
            message = "Please enter a valid PAN number")
    private String pan;

    private Agent agentId;
}