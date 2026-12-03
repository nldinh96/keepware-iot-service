package com.kepware.iot.domain.repository;

import com.kepware.iot.domain.entity.WriteCommandLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface WriteCommandLogRepository extends JpaRepository<WriteCommandLogEntity, Long> {
    List<WriteCommandLogEntity> findTop50ByOrderByExecutedAtDesc();
}
