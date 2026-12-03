package com.kepware.iot.dto;

import com.kepware.iot.domain.entity.ChannelEntity;
import jakarta.validation.constraints.NotBlank;

import java.time.Instant;
import java.util.Map;

public final class ChannelDtos {

    private ChannelDtos() {}

    public record CreateChannelRequest(
            @NotBlank String name,
            String driver,
            String description,
            Map<String, Object> extraProperties
    ) {}

    public record UpdateChannelRequest(
            String newName,
            String description,
            Map<String, Object> extraProperties
    ) {}

    public record ChannelResponse(
            Long id,
            String name,
            String driver,
            String description,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static ChannelResponse from(ChannelEntity entity) {
            return new ChannelResponse(
                    entity.getId(),
                    entity.getName(),
                    entity.getDriver(),
                    entity.getDescription(),
                    entity.getCreatedAt(),
                    entity.getUpdatedAt()
            );
        }
    }
}
