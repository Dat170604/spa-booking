package com.spa.spabookingservice.repository;

import com.spa.spabookingservice.entity.UserEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<UserEntity, Long> {
    // Email/SĐT của tài khoản đã xóa mềm vẫn bị coi là đã dùng (ràng buộc UNIQUE ở DB)
    Optional<UserEntity> findByEmail(String email);
    Boolean existsByEmail(String email);
    Boolean existsByPhone(String phone);

    @Query("SELECT u FROM UserEntity u JOIN u.roles r WHERE u.branch.id = :branchId AND r.name = 'ROLE_STAFF' AND u.status = 'ACTIVE' AND u.deleted = false")
    List<UserEntity> findActiveStaffByBranchId(@Param("branchId") Long branchId);

    @Query("SELECT DISTINCT u FROM UserEntity u JOIN u.roles r WHERE r.name = :roleName AND u.deleted = false")
    List<UserEntity> findAllByRoleName(@Param("roleName") String roleName);

    @Query("SELECT DISTINCT u FROM UserEntity u LEFT JOIN u.roles r WHERE u.deleted = false AND (" +
            "(:keyword IS NULL OR :keyword = '' OR LOWER(u.fullName) LIKE LOWER(CONCAT('%', :keyword, '%')) " +
            "OR LOWER(u.email) LIKE LOWER(CONCAT('%', :keyword, '%')) " +
            "OR u.phone LIKE CONCAT('%', :keyword, '%')) " +
            "AND (:roleName IS NULL OR :roleName = '' OR r.name = :roleName))")
    Page<UserEntity> searchUsers(@Param("keyword") String keyword, @Param("roleName") String roleName, Pageable pageable);
}
