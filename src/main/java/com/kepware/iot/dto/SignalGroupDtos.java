package com.kepware.iot.dto;

import com.kepware.iot.domain.entity.SignalGroupEntity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public final class SignalGroupDtos {

    private SignalGroupDtos() {}

    public record CreateSignalGroupRequest(
            @NotNull Long deviceId,
            Long parentGroupId,
            @NotBlank String name,
            String description
    ) {}

    public record UpdateSignalGroupRequest(
            String newName,
            String description
    ) {}

    public record SignalGroupResponse(
            Long id,
            Long deviceId,
            Long parentGroupId,
            String name,
            String description,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static SignalGroupResponse from(SignalGroupEntity entity) {
            return new SignalGroupResponse(
                    entity.getId(),
                    entity.getDevice().getId(),
                    entity.getParentGroup() != null ? entity.getParentGroup().getId() : null,
                    entity.getName(),
                    entity.getDescription(),
                    entity.getCreatedAt(),
                    entity.getUpdatedAt()
            );
        }
    }
}
