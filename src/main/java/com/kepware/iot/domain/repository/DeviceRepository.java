package com.kepware.iot.domain.repository;

import com.kepware.iot.domain.entity.DeviceEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DeviceRepository extends JpaRepository<DeviceEntity, Long> {
    List<DeviceEntity> findByChannelId(Long channelId);
    Optional<DeviceEntity> findByChannelIdAndName(Long channelId, String name);
}
