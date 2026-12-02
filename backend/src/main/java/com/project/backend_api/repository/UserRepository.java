package com.project.backend_api.repository;

import com.project.backend_api.domain.user.User;
import com.project.backend_api.domain.user.UserRole;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {
    
    // 이메일로 유저 찾기 (로그인 시 사용)
    Optional<User> findByEmail(String email);

    @Query("select u.id from User u where u.email = :email and u.role = :role")
    Optional<Long> findIdByEmailAndRole(@Param("email") String email, @Param("role") UserRole role);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.email = :email")
    Optional<User> findByEmailForUpdate(@Param("email") String email);
    
    // 이메일 중복 가입 방지용
    boolean existsByEmail(String email);
}