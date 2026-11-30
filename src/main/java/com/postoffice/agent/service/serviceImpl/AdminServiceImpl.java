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
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
public class AdminServiceImpl implements AdminService {

    private final AdminRepository adminRepository;
    private static final String ADMIN_CREATION_LOCK = "post_office_admin_creation";

    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;
    private final RefreshTokenService refreshTokenService;

    public AdminServiceImpl(
            AdminRepository adminRepository,
            PasswordEncoder passwordEncoder,
            JdbcTemplate jdbcTemplate, RefreshTokenService refreshTokenService) {
        this.adminRepository = adminRepository;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
        this.refreshTokenService = refreshTokenService;
    }

    @Override
    @Transactional
    public AdminResponse createFirstAdmin(AdminRequest request) {

        /*
         * MySQL named locks are shared across application instances. The lock is
         * held until the transaction finishes, so another request cannot pass
         * the count check while this Admin insert is still uncommitted.
         */
        acquireAdminCreationLock();

        if (adminRepository.count() > 0) {
            throw new ConflictException(
                    "An admin already exists. Only one admin can be created in the application."
            );
        }

        log.info("Creating the first admin with username: {}", request.getUsername());

        if (adminRepository.existsByUsername(request.getUsername())) {
            throw new ConflictException("Admin username already exists");
        }

        Admin admin = AdminMapper.toEntity(request);
        admin.setPassword(passwordEncoder.encode(request.getPassword()));
        admin.setAdminStatus(AdminStatus.ACTIVE);

        Admin savedAdmin = adminRepository.save(admin);

        log.info("First and only admin created successfully. Admin ID: {}", savedAdmin.getAdminId());

        return AdminMapper.toResponse(savedAdmin);
    }

    /**
     * Acquires a MySQL session-level lock and releases it only after the
     * surrounding Spring transaction commits or rolls back.
     */
    private void acquireAdminCreationLock() {

        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException(
                    "Admin creation must run inside an active transaction."
            );
        }

        Integer lockAcquired = jdbcTemplate.queryForObject(
                "SELECT GET_LOCK(?, 10)",
                Integer.class,
                ADMIN_CREATION_LOCK
        );

        if (!Integer.valueOf(1).equals(lockAcquired)) {
            throw new ConflictException(
                    "Admin creation is already being processed. Please try again."
            );
        }

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        try {
                            Integer lockReleased = jdbcTemplate.queryForObject(
                                    "SELECT RELEASE_LOCK(?)",
                                    Integer.class,
                                    ADMIN_CREATION_LOCK
                            );

                            if (!Integer.valueOf(1).equals(lockReleased)) {
                                log.error("Could not release the Admin creation database lock. Result: {}", lockReleased);
                            }
                        } catch (Exception exception) {
                            // Do not hide the transaction result; closing the DB session also releases its named locks.
                            log.error("Error while releasing the Admin creation database lock", exception);
                        }
                    }
                }
        );
    }

    //Get Admins By ID
    //Get Admins By ID
    @Override
    @Transactional(readOnly = true)
    public AdminResponse getAdminById(Long adminId) {

        log.debug("Fetching admin with ID: {}", adminId);

        Admin admin = adminRepository.findById(adminId)
                .orElseThrow(() -> {
                    log.warn("Admin not found with ID: {}", adminId);
                    return new ResourceNotFoundException("Admin not found with id: " + adminId);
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

        log.info("Updating admin with ID: {}", adminId);
        Admin existingAdmin = adminRepository.findById(adminId)
                .orElseThrow(() -> new ResourceNotFoundException("Admin not found with id: " + adminId));

        String originalUsername = existingAdmin.getUsername();
        boolean credentialsChanged = false;

        // Update admin username
        if (request.getUsername() != null
                && !request.getUsername().isBlank()
                && !request.getUsername().equals(existingAdmin.getUsername())) {

            if (adminRepository.existsByUsername(request.getUsername())) {
                throw new ResourceNotFoundException("Admin not found with id: " + adminId);
            }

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

        log.info("Deactivating admin with ID: {}", adminId);

        Admin admin = adminRepository.findById(adminId)
                .orElseThrow(() -> new ResourceNotFoundException("Admin not found with id: " + adminId));

        if (admin.getAdminStatus() == AdminStatus.INACTIVE) {

            log.warn("Admin is already inactive. Admin ID: {}", adminId);
            throw new BusinessException("Admin is already inactive");
        }


        admin.setAdminStatus(AdminStatus.INACTIVE);
        refreshTokenService.revokeAll(admin.getUsername());
        Admin deactivatedAdmin = adminRepository.save(admin);

        log.info("Admin deactivated successfully. Admin ID: {}", adminId);

        return AdminMapper.toResponse(deactivatedAdmin);
    }
}