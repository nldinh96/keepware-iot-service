package com.kepware.iot.domain.repository;

import com.kepware.iot.domain.entity.ChannelEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ChannelRepository extends JpaRepository<ChannelEntity, Long> {
    Optional<ChannelEntity> findByName(String name);
    boolean existsByName(String name);
}
