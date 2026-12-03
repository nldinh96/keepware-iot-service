package com.kepware.iot.domain.repository;

import com.kepware.iot.domain.AgentType;
import com.kepware.iot.domain.entity.IoTGatewayAgentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface IoTGatewayAgentRepository extends JpaRepository<IoTGatewayAgentEntity, Long> {
    Optional<IoTGatewayAgentEntity> findByName(String name);
    List<IoTGatewayAgentEntity> findByAgentType(AgentType agentType);
}
