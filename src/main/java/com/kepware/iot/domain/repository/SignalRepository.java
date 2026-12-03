package com.kepware.iot.domain.repository;

import com.kepware.iot.domain.entity.SignalEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SignalRepository extends JpaRepository<SignalEntity, Long> {
    List<SignalEntity> findByDeviceId(Long deviceId);
    List<SignalEntity> findByGroupId(Long groupId);
    Optional<SignalEntity> findByFullTagPath(String fullTagPath);
}
