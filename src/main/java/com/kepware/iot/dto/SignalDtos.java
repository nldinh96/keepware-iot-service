package com.kepware.iot.dto;

import com.kepware.iot.domain.PublishMode;
import com.kepware.iot.domain.entity.SignalEntity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public final class SignalDtos {

    private SignalDtos() {}

    public record CreateSignalRequest(
            @NotNull Long deviceId,
            Long groupId,
            @NotBlank String name,
            @NotBlank String tagAddress,
            Integer dataType,
            Integer readWriteAccess,
            Integer scanRateMs,
            @NotNull PublishMode publishMode,
            Double deadbandPercent,
            Boolean restExposed,
            String description
    ) {}

    public record UpdateSignalRequest(
            String tagAddress,
            Integer dataType,
            Integer readWriteAccess,
            Integer scanRateMs,
            PublishMode publishMode,
            Double deadbandPercent,
            Boolean restExposed,
            String description
    ) {}

    public record SignalResponse(
            Long id,
            Long deviceId,
            Long groupId,
            String name,
            String tagAddress,
            int dataType,
            int readWriteAccess,
            int scanRateMs,
            PublishMode publishMode,
            double deadbandPercent,
            boolean restExposed,
            String fullTagPath,
            String iotItemName,
            String description,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static SignalResponse from(SignalEntity entity) {
            return new SignalResponse(
                    entity.getId(),
                    entity.getDevice().getId(),
                    entity.getGroup() != null ? entity.getGroup().getId() : null,
                    entity.getName(),
                    entity.getTagAddress(),
                    entity.getDataType(),
                    entity.getReadWriteAccess(),
                    entity.getScanRateMs(),
                    entity.getPublishMode(),
                    entity.getDeadbandPercent(),
                    entity.isRestExposed(),
                    entity.getFullTagPath(),
                    entity.getIotItemName(),
                    entity.getDescription(),
                    entity.getCreatedAt(),
                    entity.getUpdatedAt()
            );
        }
    }
}
