package com.tomato.user.repository;

import java.util.Optional;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.user.entity.AccountCredential;

public interface AccountCredentialRepository extends JpaRepository<AccountCredential, Long> {
	Optional<AccountCredential> findByUsernameIgnoreCase(String username);
	List<AccountCredential> findByRoleAndEnabledTrueOrderByUsername(String role);
	List<AccountCredential> findByRoleOrderByUsername(String role);
}
