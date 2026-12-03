package com.kepware.iot.dto;

import com.kepware.iot.domain.entity.DeviceEntity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public final class DeviceDtos {

    private DeviceDtos() {}

    public record CreateDeviceRequest(
            @NotNull Long channelId,
            @NotBlank String name,
            String assetCode,
            Integer deviceModel,
            String deviceIdString,
            Integer scanModeRateMs,
            Boolean dataCollection,
            String description
    ) {}

    public record UpdateDeviceRequest(
            String newName,
            String assetCode,
            Integer scanModeRateMs,
            Boolean dataCollection,
            String description
    ) {}

    public record DeviceResponse(
            Long id,
            Long channelId,
            String channelName,
            String name,
            String assetCode,
            String driver,
            int deviceModel,
            String deviceIdString,
            int scanModeRateMs,
            boolean dataCollection,
            String description,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static DeviceResponse from(DeviceEntity entity) {
            return new DeviceResponse(
                    entity.getId(),
                    entity.getChannel().getId(),
                    entity.getChannel().getName(),
                    entity.getName(),
                    entity.getAssetCode(),
                    entity.getDriver(),
                    entity.getDeviceModel(),
                    entity.getDeviceIdString(),
                    entity.getScanModeRateMs(),
                    entity.isDataCollection(),
                    entity.getDescription(),
                    entity.getCreatedAt(),
                    entity.getUpdatedAt()
            );
        }
    }
}
