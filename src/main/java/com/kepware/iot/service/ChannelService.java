package com.kepware.iot.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kepware.iot.domain.entity.ChannelEntity;
import com.kepware.iot.domain.entity.DeviceEntity;
import com.kepware.iot.domain.entity.SignalEntity;
import com.kepware.iot.domain.repository.ChannelRepository;
import com.kepware.iot.domain.repository.DeviceRepository;
import com.kepware.iot.domain.repository.SignalGroupRepository;
import com.kepware.iot.domain.repository.SignalRepository;
import com.kepware.iot.dto.ChannelDtos.*;
import com.kepware.iot.kepware.KepwareConfigClient;
import com.kepware.iot.kepware.KepwareNameHelper;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ChannelService {

    private static final String CHANNELS = "channels";
    private static final String DEFAULT_DRIVER = "Simulator";

    private final KepwareConfigClient kepwareClient;
    private final ChannelRepository channelRepository;
    private final DeviceRepository deviceRepository;
    private final SignalGroupRepository signalGroupRepository;
    private final SignalRepository signalRepository;
    private final IoTGatewayService ioTGatewayService;
    private final ObjectMapper objectMapper;

    public ChannelService(
            KepwareConfigClient kepwareClient,
            ChannelRepository channelRepository,
            DeviceRepository deviceRepository,
            SignalGroupRepository signalGroupRepository,
            SignalRepository signalRepository,
            IoTGatewayService ioTGatewayService,
            ObjectMapper objectMapper
    ) {
        this.kepwareClient = kepwareClient;
        this.channelRepository = channelRepository;
        this.deviceRepository = deviceRepository;
        this.signalGroupRepository = signalGroupRepository;
        this.signalRepository = signalRepository;
        this.ioTGatewayService = ioTGatewayService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public ChannelResponse create(CreateChannelRequest req) {
        KepwareNameHelper.validateKepwareName(req.name(), "Channel name");
        String driver = (req.driver() != null && !req.driver().isBlank()) ? req.driver() : DEFAULT_DRIVER;

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("common.ALLTYPES_NAME", req.name());
        payload.put("servermain.MULTIPLE_TYPES_DEVICE_DRIVER", driver);
        if (req.description() != null) {
            payload.put("common.ALLTYPES_DESCRIPTION", req.description());
        }
        if (req.extraProperties() != null) {
            payload.putAll(req.extraProperties());
        }

        kepwareClient.post(payload, CHANNELS);

        ChannelEntity entity = new ChannelEntity();
        entity.setName(req.name());
        entity.setDriver(driver);
        entity.setDescription(req.description());
        entity.setPropertiesJson(serializeExtra(req.extraProperties()));

        return ChannelResponse.from(channelRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public List<ChannelResponse> list() {
        return channelRepository.findAll().stream()
                .map(ChannelResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ChannelResponse get(Long id) {
        return ChannelResponse.from(findEntity(id));
    }

    @Transactional
    public ChannelResponse update(Long id, UpdateChannelRequest req) {
        ChannelEntity entity = findEntity(id);
        String currentName = entity.getName();

        Map<String, Object> updates = new LinkedHashMap<>();
        if (req.newName() != null && !req.newName().isBlank()) {
            KepwareNameHelper.validateKepwareName(req.newName(), "Channel newName");
            updates.put("common.ALLTYPES_NAME", req.newName());
            entity.setName(req.newName());
        }
        if (req.description() != null) {
            updates.put("common.ALLTYPES_DESCRIPTION", req.description());
            entity.setDescription(req.description());
        }
        if (req.extraProperties() != null) {
            updates.putAll(req.extraProperties());
            entity.setPropertiesJson(serializeExtra(req.extraProperties()));
        }

        if (!updates.isEmpty()) {
            kepwareClient.getAndPut(updates, CHANNELS, currentName);
        }

        return ChannelResponse.from(channelRepository.save(entity));
    }

    @Transactional
    public void delete(Long id) {
        ChannelEntity entity = findEntity(id);
        List<DeviceEntity> devices = deviceRepository.findByChannelId(id);
        for (DeviceEntity device : devices) {
            List<SignalEntity> signals = signalRepository.findByDeviceId(device.getId());
            for (SignalEntity signal : signals) {
                ioTGatewayService.unbindSignalFromGateway(signal);
            }
            signalRepository.deleteAll(signals);
            signalGroupRepository.deleteAll(signalGroupRepository.findByDeviceId(device.getId()));
        }
        kepwareClient.deleteIfExists(CHANNELS, entity.getName());
        deviceRepository.deleteAll(devices);
        channelRepository.delete(entity);
    }

    public ChannelEntity findEntity(Long id) {
        return channelRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Channel not found: " + id));
    }

    private String serializeExtra(Map<String, Object> extra) {
        if (extra == null || extra.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(extra);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid extraProperties JSON", e);
        }
    }
}
