package com.postoffice.agent.repository;

import com.postoffice.agent.entity.Admin;
import com.postoffice.agent.enums.AdminStatus;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.List;

public interface AdminRepository extends JpaRepository<Admin, Long> {

    Optional<Admin> findByUsername(String username);

    boolean existsByUsername(String username);

    boolean existsByUsernameAndAdminIdNot(String username, Long adminId);

    // Locks active Admin rows in a stable order so concurrent deactivation
    // requests cannot both pass the last-active-admin check.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Admin> findAllByAdminStatusOrderByAdminIdAsc(AdminStatus adminStatus);
}