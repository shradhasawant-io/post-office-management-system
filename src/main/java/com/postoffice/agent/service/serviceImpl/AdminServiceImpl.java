package com.postoffice.agent.service.serviceImpl;

import com.postoffice.agent.dto.admin.AdminRequest;
import com.postoffice.agent.dto.admin.AdminResponse;
import com.postoffice.agent.entity.Admin;
import com.postoffice.agent.enums.AdminStatus;
import com.postoffice.agent.exception.BusinessException;
import com.postoffice.agent.exception.ConflictException;
import com.postoffice.agent.exception.ResourceNotFoundException;
import com.postoffice.agent.mapper.AdminMapper;
import com.postoffice.agent.repository.AdminRepository;
import com.postoffice.agent.service.AdminService;
import com.postoffice.agent.security.AuthenticatedAdminService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
public class AdminServiceImpl implements AdminService {

    private final AdminRepository adminRepository;
    private final PasswordEncoder passwordEncoder;
    private final UsernameUniquenessService usernameUniquenessService;
    private final AuthenticatedAdminService authenticatedAdminService;
    private final RefreshTokenService refreshTokenService;

    public AdminServiceImpl(
            AdminRepository adminRepository,
            PasswordEncoder passwordEncoder,
            UsernameUniquenessService usernameUniquenessService,
            AuthenticatedAdminService authenticatedAdminService,
            RefreshTokenService refreshTokenService) {
        this.adminRepository = adminRepository;
        this.passwordEncoder = passwordEncoder;
        this.usernameUniquenessService = usernameUniquenessService;
        this.authenticatedAdminService = authenticatedAdminService;
        this.refreshTokenService = refreshTokenService;
    }

    @Override
    @Transactional
    public AdminResponse createFirstAdmin(AdminRequest request) {

        usernameUniquenessService.acquireGlobalUsernameLock();

        // Allow public creation only for the first admin
        if (adminRepository.count() > 0) {
            throw new ConflictException(
                    "An admin already exists. Only one admin can be created in the application."
            );
        }

        log.info("Creating the first admin with username: {}", request.getUsername());

        usernameUniquenessService.validateAdminUsername(request.getUsername(), null);

        Admin admin = AdminMapper.toEntity(request);

        admin.setPassword(passwordEncoder.encode(request.getPassword()));
        admin.setAdminStatus(AdminStatus.ACTIVE);

        Admin savedAdmin = adminRepository.save(admin);

        log.info("First admin created successfully. Admin ID: {}", savedAdmin.getAdminId());

        return AdminMapper.toResponse(savedAdmin);
    }

    //Get Admins By ID
    @Override
    @Transactional(readOnly = true)
    public AdminResponse getAdminById(Long adminId) {

        log.debug("Fetching admin with ID: {}", adminId);

        Admin admin = adminRepository.findById(adminId)
                .orElseThrow(() -> {
                    log.warn("Admin not found with ID: {}", adminId);
                    return new RuntimeException("Admin not found with id: " + adminId);
                });
        return AdminMapper.toResponse(admin);
    }

    //Get All Admins
    @Override
    @Transactional(readOnly = true)
    public List<AdminResponse> getAllAdmins() {

        log.debug("Fetching all admins");

        List<Admin> admins = adminRepository.findAll();
        return admins.stream()
                .map(AdminMapper::toResponse)
                .toList();
    }

    //Update Admin
    @Override
    @Transactional
    public AdminResponse updateAdmin(Long adminId, AdminRequest request) {

        // Acquire before repository reads so a waiting transaction does not
        // validate against an earlier MySQL REPEATABLE READ snapshot.
        usernameUniquenessService.acquireGlobalUsernameLock();

        log.info("Updating admin with ID: {}", adminId);

        Admin existingAdmin = adminRepository.findById(adminId)
                .orElseThrow(() -> {
                    log.warn("Admin update failed. Admin not found with ID: {}", adminId);
                    return new RuntimeException("Admin not found with id: " + adminId);
                });

        String originalUsername = existingAdmin.getUsername();
        boolean credentialsChanged = false;

        // Update admin username
        if (request.getUsername() != null
                && !request.getUsername().isBlank()
                && !request.getUsername().equals(existingAdmin.getUsername())) {

            usernameUniquenessService.validateAdminUsername(
                    request.getUsername(), adminId);

            existingAdmin.setUsername(request.getUsername());
            credentialsChanged = true;
        }

        // Update recovery email when supplied. Existing accounts may initially have no email.
        if (request.getEmail() != null && !request.getEmail().isBlank()) {
            existingAdmin.setEmail(request.getEmail().trim());
        }

        // Update admin name
        if (request.getAdminName() != null
                && !request.getAdminName().isBlank()) {
            existingAdmin.setAdminName(request.getAdminName());
        }

        //Password is optional during update.If no password is supplied, keep the existing BCrypt hash unchanged
        if (request.getPassword() != null && !request.getPassword().isBlank()) {
            existingAdmin.setPassword(passwordEncoder.encode(request.getPassword()));
            credentialsChanged = true;

            log.info("Password updated for admin ID: {}", adminId);
        }

        Admin updatedAdmin = adminRepository.save(existingAdmin);

        if (credentialsChanged) {
            refreshTokenService.revokeAll(originalUsername);
        }

        log.info("Admin updated successfully. Admin ID: {}", adminId);

        return AdminMapper.toResponse(updatedAdmin);
    }

    @Override
    @Transactional
    public AdminResponse deactivateAdmin(Long adminId) {

        Long authenticatedAdminId =
                authenticatedAdminService.getAuthenticatedAdminId();

        // Lock every currently active Admin row in a deterministic order.
        // Concurrent deactivation requests serialize on these rows.
        List<Admin> activeAdmins =
                adminRepository.findAllByAdminStatusOrderByAdminIdAsc(
                        AdminStatus.ACTIVE
                );

        if (authenticatedAdminId.equals(adminId)) {
            throw new BusinessException(
                    "You cannot deactivate your own admin account"
            );
        }

        Admin admin = adminRepository.findById(adminId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Admin not found with id: " + adminId
                        )
                );

        if (admin.getAdminStatus() == AdminStatus.INACTIVE) {
            throw new BusinessException("Admin is already inactive");
        }

        if (activeAdmins.size() <= 1) {
            throw new BusinessException(
                    "The last active admin cannot be deactivated"
            );
        }

        admin.setAdminStatus(AdminStatus.INACTIVE);
        refreshTokenService.revokeAll(admin.getUsername());
        Admin deactivatedAdmin = adminRepository.save(admin);

        log.info(
                "Admin {} deactivated by Admin {}",
                adminId,
                authenticatedAdminId
        );

        return AdminMapper.toResponse(deactivatedAdmin);
    }
}
