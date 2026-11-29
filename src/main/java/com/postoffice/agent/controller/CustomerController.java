package com.postoffice.agent.controller;

import com.postoffice.agent.dto.customer.CustomerRequest;
import com.postoffice.agent.dto.customer.CustomerResponse;
import com.postoffice.agent.service.CustomerService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Operation;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;

@RestController
@RequestMapping("/api/customers")
public class CustomerController {

    private final CustomerService customerService;

    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    // CREATE CUSTOMER
    @PostMapping
    @PreAuthorize("hasRole('AGENT')")
    public CustomerResponse createCustomer(@Valid @RequestBody CustomerRequest request) {
        return customerService.createCustomer(request);
    }

//    // ADMIN ONLY: retrieves customers across all agents. Agents must use /search.
//    @Operation(
//            summary = "Get all customers (Admin only)",
//            description = "ADMIN only. AGENT users must use GET /api/customers/search to retrieve their own assigned customers."
//    )
    @GetMapping
    @PreAuthorize("hasRole('AGENT')")
    public Page<CustomerResponse> getAllCustomers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return customerService.getAllCustomers(createPageable(page, size, "customerId"));
    }

    // GET CUSTOMERS BY AGENT ID
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('AGENT')")
    public CustomerResponse getCustomerById(@PathVariable Long id) {
        return customerService.getCustomerById(id);
    }

    // UPDATE CUSTOMER
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('AGENT')")
    public CustomerResponse updateCustomer(@PathVariable Long id, @Valid @RequestBody CustomerRequest request) {
        return customerService.updateCustomer(id, request);
    }


    // SOFT DELETE CUSTOMER (AGENT CAN DELETE ONLY OWN CUSTOMERS)
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('AGENT')")
    public ResponseEntity<Void> deleteCustomer(@PathVariable Long id) {
        customerService.deleteCustomer(id);
        return ResponseEntity.noContent().build();
    }

    // AGENT ONLY: searches only customers assigned to the authenticated agent.
    @Operation(
            summary = "Search my customers (Agent only)",
            description = "AGENT only. Results are restricted server-side to the authenticated agent. Use keyword (optional), page (default 0), and size (default 20)."
    )
    @GetMapping("/search")
    @PreAuthorize("hasRole('AGENT')")
    public Page<CustomerResponse> searchCustomers(
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return customerService.searchCustomers(keyword,
                createPageable(page, size, "customerId"));
    }


    // GET AGENT'S CUSTOMERS BY ADMIN
    @GetMapping("/agents/{agentId}")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<CustomerResponse> getCustomersByAgent(
            @PathVariable Long agentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return customerService.getCustomersByAgentId(
                agentId, createPageable(page, size, "customerId"));
    }

    private Pageable createPageable(int page, int size, String sortProperty) {
        if (page < 0) {
            throw new IllegalArgumentException("Page number must be zero or greater");
        }
        if (size < 1 || size > 100) {
            throw new IllegalArgumentException("Page size must be between 1 and 100");
        }
        return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, sortProperty));
    }
}
