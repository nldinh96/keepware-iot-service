package com.kepware.iot.dto;

import com.kepware.iot.domain.AgentType;
import com.kepware.iot.domain.PublishMode;
import com.kepware.iot.domain.entity.IoTGatewayAgentEntity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public final class IoTGatewayDtos {

    private IoTGatewayDtos() {}

    public record ConfigureMqttAgentRequest(
            @NotBlank String name,
            @NotNull PublishMode publishMode,
            String brokerUrl,
            @NotBlank String topic,
            Integer rateMs,
            Integer qos,
            Boolean wideFormat,
            Boolean enabled
    ) {}

    public record ConfigureRestServerRequest(
            @NotBlank String name,
            Integer port,
            Boolean useHttps,
            Boolean allowAnonymous,
            Boolean enableWriteEndpoint,
            String corsAllowedOrigins,
            Boolean enabled
    ) {}

    public record IoTGatewayAgentResponse(
            Long id,
            String name,
            AgentType agentType,
            boolean enabled,
            String publishType,
            String publishFormat,
            Integer rateMs,
            String brokerUrl,
            String topic,
            Integer qos,
            Integer port,
            Boolean useHttps,
            Boolean allowAnonymous,
            Boolean enableWriteEndpoint
    ) {
        public static IoTGatewayAgentResponse from(IoTGatewayAgentEntity e) {
            return new IoTGatewayAgentResponse(
                    e.getId(),
                    e.getName(),
                    e.getAgentType(),
                    e.isEnabled(),
                    e.getPublishType(),
                    e.getPublishFormat(),
                    e.getRateMs(),
                    e.getBrokerUrl(),
                    e.getTopic(),
                    e.getQos(),
                    e.getPort(),
                    e.getUseHttps(),
                    e.getAllowAnonymous(),
                    e.getEnableWriteEndpoint()
            );
        }
    }

    public record SetupDefaultGatewayResponse(
            IoTGatewayAgentResponse cycleAgent,
            IoTGatewayAgentResponse onchangeAgent,
            IoTGatewayAgentResponse restServer
    ) {}

    public record RegisterGatewayTagRequest(
            @NotBlank String agentName,
            AgentType agentType,
            Long signalId,
            String fullTagPath,
            String itemName,
            Integer scanRateMs,
            Double deadbandPercent,
            Boolean sendEveryScan,
            Boolean enabled
    ) {}

    public record RegisterGatewayTagResponse(
            String agentName,
            AgentType agentType,
            String itemName,
            String fullTagPath,
            int scanRateMs,
            double deadbandPercent,
            boolean sendEveryScan,
            boolean enabled
    ) {}
}
