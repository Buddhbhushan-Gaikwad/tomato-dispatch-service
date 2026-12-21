package com.tomato.admin.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.tomato.admin.entity.AdminAuditLog;

public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLog, Long> {
	long deleteByTargetTypeAndTargetId(String targetType, String targetId);
	long deleteByActorId(Long actorId);

	@Query("""
			select a from AdminAuditLog a
			where (:actionType is null or a.actionType = :actionType)
			  and (:targetType is null or a.targetType = :targetType)
			  and (:targetId is null or a.targetId = :targetId)
			""")
	Page<AdminAuditLog> findFiltered(@Param("actionType") String actionType,
			@Param("targetType") String targetType, @Param("targetId") String targetId,
			Pageable pageable);
}
