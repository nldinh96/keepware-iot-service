package com.kepware.iot.service;

import com.kepware.iot.domain.entity.ChannelEntity;
import com.kepware.iot.domain.entity.DeviceEntity;
import com.kepware.iot.domain.entity.SignalEntity;
import com.kepware.iot.domain.repository.DeviceRepository;
import com.kepware.iot.domain.repository.SignalGroupRepository;
import com.kepware.iot.domain.repository.SignalRepository;
import com.kepware.iot.dto.DeviceDtos.*;
import com.kepware.iot.kepware.KepwareConfigClient;
import com.kepware.iot.kepware.KepwareNameHelper;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class DeviceService {

    private static final String CHANNELS = "channels";
    private static final String DEVICES = "devices";

    private final KepwareConfigClient kepwareClient;
    private final ChannelService channelService;
    private final DeviceRepository deviceRepository;
    private final SignalGroupRepository signalGroupRepository;
    private final SignalRepository signalRepository;
    private final IoTGatewayService ioTGatewayService;

    public DeviceService(
            KepwareConfigClient kepwareClient,
            ChannelService channelService,
            DeviceRepository deviceRepository,
            SignalGroupRepository signalGroupRepository,
            SignalRepository signalRepository,
            IoTGatewayService ioTGatewayService
    ) {
        this.kepwareClient = kepwareClient;
        this.channelService = channelService;
        this.deviceRepository = deviceRepository;
        this.signalGroupRepository = signalGroupRepository;
        this.signalRepository = signalRepository;
        this.ioTGatewayService = ioTGatewayService;
    }

    @Transactional
    public DeviceResponse create(CreateDeviceRequest req) {
        KepwareNameHelper.validateKepwareName(req.name(), "Device name");
        ChannelEntity channel = channelService.findEntity(req.channelId());

        int deviceModel = req.deviceModel() != null ? req.deviceModel() : 0;
        String deviceIdStr = (req.deviceIdString() != null && !req.deviceIdString().isBlank()) ? req.deviceIdString() : "1";
        int scanRateMs = req.scanModeRateMs() != null ? req.scanModeRateMs() : 1000;
        boolean dataCollection = req.dataCollection() == null || req.dataCollection();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("common.ALLTYPES_NAME", req.name());
        payload.put("servermain.MULTIPLE_TYPES_DEVICE_DRIVER", channel.getDriver());
        payload.put("servermain.DEVICE_MODEL", deviceModel);
        payload.put("servermain.DEVICE_ID_FORMAT", 1);
        payload.put("servermain.DEVICE_ID_STRING", deviceIdStr);
        payload.put("servermain.DEVICE_DATA_COLLECTION", dataCollection);
        payload.put("servermain.DEVICE_SCAN_MODE", 0);
        payload.put("servermain.DEVICE_SCAN_MODE_RATE_MS", scanRateMs);
        if (req.description() != null) {
            payload.put("common.ALLTYPES_DESCRIPTION", req.description());
        }

        kepwareClient.post(payload, CHANNELS, channel.getName(), DEVICES);

        DeviceEntity entity = new DeviceEntity();
        entity.setChannel(channel);
        entity.setName(req.name());
        entity.setAssetCode(req.assetCode());
        entity.setDriver(channel.getDriver());
        entity.setDeviceModel(deviceModel);
        entity.setDeviceIdString(deviceIdStr);
        entity.setScanModeRateMs(scanRateMs);
        entity.setDataCollection(dataCollection);
        entity.setDescription(req.description());

        return DeviceResponse.from(deviceRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public List<DeviceResponse> list(Long channelId) {
        List<DeviceEntity> devices = channelId != null
                ? deviceRepository.findByChannelId(channelId)
                : deviceRepository.findAll();
        return devices.stream().map(DeviceResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public DeviceResponse get(Long id) {
        return DeviceResponse.from(findEntity(id));
    }

    @Transactional
    public DeviceResponse update(Long id, UpdateDeviceRequest req) {
        DeviceEntity entity = findEntity(id);
        String currentName = entity.getName();

        Map<String, Object> updates = new LinkedHashMap<>();
        if (req.newName() != null && !req.newName().isBlank()) {
            KepwareNameHelper.validateKepwareName(req.newName(), "Device newName");
            updates.put("common.ALLTYPES_NAME", req.newName());
            entity.setName(req.newName());
        }
        if (req.assetCode() != null) {
            entity.setAssetCode(req.assetCode());
        }
        if (req.scanModeRateMs() != null) {
            updates.put("servermain.DEVICE_SCAN_MODE_RATE_MS", req.scanModeRateMs());
            entity.setScanModeRateMs(req.scanModeRateMs());
        }
        if (req.dataCollection() != null) {
            updates.put("servermain.DEVICE_DATA_COLLECTION", req.dataCollection());
            entity.setDataCollection(req.dataCollection());
        }
        if (req.description() != null) {
            updates.put("common.ALLTYPES_DESCRIPTION", req.description());
            entity.setDescription(req.description());
        }

        if (!updates.isEmpty()) {
            kepwareClient.getAndPut(updates, CHANNELS, entity.getChannel().getName(), DEVICES, currentName);
        }

        return DeviceResponse.from(deviceRepository.save(entity));
    }

    @Transactional
    public void delete(Long id) {
        DeviceEntity entity = findEntity(id);
        List<SignalEntity> signals = signalRepository.findByDeviceId(id);
        for (SignalEntity signal : signals) {
            ioTGatewayService.unbindSignalFromGateway(signal);
        }
        kepwareClient.deleteIfExists(CHANNELS, entity.getChannel().getName(), DEVICES, entity.getName());
        signalRepository.deleteAll(signals);
        signalGroupRepository.deleteAll(signalGroupRepository.findByDeviceId(id));
        deviceRepository.delete(entity);
    }

    public DeviceEntity findEntity(Long id) {
        return deviceRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Device not found: " + id));
    }
}
