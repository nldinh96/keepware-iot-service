package com.kepware.iot.service;

import com.kepware.iot.domain.PublishMode;
import com.kepware.iot.domain.entity.DeviceEntity;
import com.kepware.iot.domain.entity.SignalEntity;
import com.kepware.iot.domain.entity.SignalGroupEntity;
import com.kepware.iot.domain.repository.SignalRepository;
import com.kepware.iot.dto.SignalDtos.*;
import com.kepware.iot.kepware.KepwareConfigClient;
import com.kepware.iot.kepware.KepwareNameHelper;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class SignalService {

    private static final String CHANNELS = "channels";
    private static final String DEVICES = "devices";
    private static final String TAG_GROUPS = "tag_groups";
    private static final String TAGS = "tags";

    private final KepwareConfigClient kepwareClient;
    private final DeviceService deviceService;
    private final SignalGroupService groupService;
    private final SignalRepository signalRepository;
    private final IoTGatewayService ioTGatewayService;

    public SignalService(
            KepwareConfigClient kepwareClient,
            DeviceService deviceService,
            SignalGroupService groupService,
            SignalRepository signalRepository,
            IoTGatewayService ioTGatewayService
    ) {
        this.kepwareClient = kepwareClient;
        this.deviceService = deviceService;
        this.groupService = groupService;
        this.signalRepository = signalRepository;
        this.ioTGatewayService = ioTGatewayService;
    }

    @Transactional
    public SignalResponse create(CreateSignalRequest req) {
        KepwareNameHelper.validateKepwareName(req.name(), "Signal name");
        DeviceEntity device = deviceService.findEntity(req.deviceId());
        SignalGroupEntity group = req.groupId() != null ? groupService.findEntity(req.groupId()) : null;

        int dataType = req.dataType() != null ? req.dataType() : 5; // 5 = Short
        int rwAccess = req.readWriteAccess() != null ? req.readWriteAccess() : 1; // 1 = Read/Write
        int scanRateMs = req.scanRateMs() != null ? req.scanRateMs() : 100;
        double deadband = req.deadbandPercent() != null ? req.deadbandPercent() : 0.0;
        boolean restExposed = req.restExposed() == null || req.restExposed();

        Map<String, Object> tagPayload = new LinkedHashMap<>();
        tagPayload.put("common.ALLTYPES_NAME", req.name());
        tagPayload.put("servermain.TAG_ADDRESS", req.tagAddress());
        tagPayload.put("servermain.TAG_DATA_TYPE", dataType);
        tagPayload.put("servermain.TAG_READ_WRITE_ACCESS", rwAccess);
        tagPayload.put("servermain.TAG_SCAN_RATE_MILLISECONDS", scanRateMs);
        if (req.description() != null) {
            tagPayload.put("common.ALLTYPES_DESCRIPTION", req.description());
        }

        kepwareClient.post(tagPayload, buildTagsCollectionPath(device, group));

        String fullTagPath = KepwareNameHelper.buildFullTagPath(device, group, req.name());
        String iotItemName = KepwareNameHelper.toIoTItemName(fullTagPath);

        SignalEntity entity = new SignalEntity();
        entity.setDevice(device);
        entity.setGroup(group);
        entity.setName(req.name());
        entity.setTagAddress(req.tagAddress());
        entity.setDataType(dataType);
        entity.setReadWriteAccess(rwAccess);
        entity.setScanRateMs(scanRateMs);
        entity.setPublishMode(req.publishMode());
        entity.setDeadbandPercent(deadband);
        entity.setRestExposed(restExposed);
        entity.setFullTagPath(fullTagPath);
        entity.setIotItemName(iotItemName);
        entity.setDescription(req.description());

        SignalEntity saved = signalRepository.save(entity);
        ioTGatewayService.bindSignalToGateway(saved);

        return SignalResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<SignalResponse> listByDevice(Long deviceId) {
        return signalRepository.findByDeviceId(deviceId).stream()
                .map(SignalResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public SignalResponse get(Long id) {
        return SignalResponse.from(findEntity(id));
    }

    @Transactional
    public SignalResponse update(Long id, UpdateSignalRequest req) {
        SignalEntity entity = findEntity(id);
        PublishMode previousMode = entity.getPublishMode();

        Map<String, Object> tagUpdates = new LinkedHashMap<>();
        if (req.tagAddress() != null && !req.tagAddress().isBlank()) {
            tagUpdates.put("servermain.TAG_ADDRESS", req.tagAddress());
            entity.setTagAddress(req.tagAddress());
        }
        if (req.dataType() != null) {
            tagUpdates.put("servermain.TAG_DATA_TYPE", req.dataType());
            entity.setDataType(req.dataType());
        }
        if (req.readWriteAccess() != null) {
            tagUpdates.put("servermain.TAG_READ_WRITE_ACCESS", req.readWriteAccess());
            entity.setReadWriteAccess(req.readWriteAccess());
        }
        if (req.scanRateMs() != null) {
            tagUpdates.put("servermain.TAG_SCAN_RATE_MILLISECONDS", req.scanRateMs());
            entity.setScanRateMs(req.scanRateMs());
        }
        if (req.description() != null) {
            tagUpdates.put("common.ALLTYPES_DESCRIPTION", req.description());
            entity.setDescription(req.description());
        }

        if (!tagUpdates.isEmpty()) {
            kepwareClient.getAndPut(tagUpdates, buildTagItemPath(entity));
        }

        if (req.publishMode() != null) {
            entity.setPublishMode(req.publishMode());
        }
        if (req.deadbandPercent() != null) {
            entity.setDeadbandPercent(req.deadbandPercent());
        }
        if (req.restExposed() != null) {
            entity.setRestExposed(req.restExposed());
        }

        SignalEntity saved = signalRepository.save(entity);
        ioTGatewayService.rebindSignal(saved, previousMode);

        return SignalResponse.from(saved);
    }

    @Transactional
    public void delete(Long id) {
        SignalEntity entity = findEntity(id);
        ioTGatewayService.unbindSignalFromGateway(entity);
        kepwareClient.deleteIfExists(buildTagItemPath(entity));
        signalRepository.delete(entity);
    }

    public SignalEntity findEntity(Long id) {
        return signalRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Signal not found: " + id));
    }

    private String[] buildTagsCollectionPath(DeviceEntity device, SignalGroupEntity group) {
        List<String> segments = new ArrayList<>();
        segments.add(CHANNELS);
        segments.add(device.getChannel().getName());
        segments.add(DEVICES);
        segments.add(device.getName());
        for (String groupName : KepwareNameHelper.buildGroupChain(group)) {
            segments.add(TAG_GROUPS);
            segments.add(groupName);
        }
        segments.add(TAGS);
        return segments.toArray(String[]::new);
    }

    private String[] buildTagItemPath(SignalEntity signal) {
        String[] collection = buildTagsCollectionPath(signal.getDevice(), signal.getGroup());
        String[] itemPath = new String[collection.length + 1];
        System.arraycopy(collection, 0, itemPath, 0, collection.length);
        itemPath[collection.length] = signal.getName();
        return itemPath;
    }
}
