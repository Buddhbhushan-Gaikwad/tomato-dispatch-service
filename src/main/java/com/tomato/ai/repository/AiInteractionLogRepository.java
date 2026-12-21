package com.tomato.ai.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tomato.ai.entity.AiInteractionLog;

public interface AiInteractionLogRepository extends JpaRepository<AiInteractionLog, Long> {}
