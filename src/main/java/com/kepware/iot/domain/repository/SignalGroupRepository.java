package com.kepware.iot.domain.repository;

import com.kepware.iot.domain.entity.SignalGroupEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SignalGroupRepository extends JpaRepository<SignalGroupEntity, Long> {
    List<SignalGroupEntity> findByDeviceId(Long deviceId);
}
