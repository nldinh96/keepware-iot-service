package com.kepware.iot.service;

import com.kepware.iot.domain.entity.DeviceEntity;
import com.kepware.iot.domain.entity.SignalEntity;
import com.kepware.iot.domain.entity.SignalGroupEntity;
import com.kepware.iot.domain.repository.SignalGroupRepository;
import com.kepware.iot.domain.repository.SignalRepository;
import com.kepware.iot.dto.SignalGroupDtos.*;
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
public class SignalGroupService {

    private static final String CHANNELS = "channels";
    private static final String DEVICES = "devices";
    private static final String TAG_GROUPS = "tag_groups";

    private final KepwareConfigClient kepwareClient;
    private final DeviceService deviceService;
    private final SignalGroupRepository groupRepository;
    private final SignalRepository signalRepository;
    private final IoTGatewayService ioTGatewayService;

    public SignalGroupService(
            KepwareConfigClient kepwareClient,
            DeviceService deviceService,
            SignalGroupRepository groupRepository,
            SignalRepository signalRepository,
            IoTGatewayService ioTGatewayService
    ) {
        this.kepwareClient = kepwareClient;
        this.deviceService = deviceService;
        this.groupRepository = groupRepository;
        this.signalRepository = signalRepository;
        this.ioTGatewayService = ioTGatewayService;
    }

    @Transactional
    public SignalGroupResponse create(CreateSignalGroupRequest req) {
        KepwareNameHelper.validateKepwareName(req.name(), "SignalGroup name");
        DeviceEntity device = deviceService.findEntity(req.deviceId());
        SignalGroupEntity parent = req.parentGroupId() != null ? findEntity(req.parentGroupId()) : null;

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("common.ALLTYPES_NAME", req.name());
        if (req.description() != null) {
            payload.put("common.ALLTYPES_DESCRIPTION", req.description());
        }

        String[] targetCollection = buildTagGroupsCollectionPath(device, parent);
        kepwareClient.post(payload, targetCollection);

        SignalGroupEntity entity = new SignalGroupEntity();
        entity.setDevice(device);
        entity.setParentGroup(parent);
        entity.setName(req.name());
        entity.setDescription(req.description());

        return SignalGroupResponse.from(groupRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public List<SignalGroupResponse> listByDevice(Long deviceId) {
        return groupRepository.findByDeviceId(deviceId).stream()
                .map(SignalGroupResponse::from)
                .toList();
    }

    @Transactional
    public SignalGroupResponse update(Long id, UpdateSignalGroupRequest req) {
        SignalGroupEntity entity = findEntity(id);
        String[] itemPath = buildTagGroupItemPath(entity);

        Map<String, Object> updates = new LinkedHashMap<>();
        if (req.newName() != null && !req.newName().isBlank()) {
            KepwareNameHelper.validateKepwareName(req.newName(), "SignalGroup newName");
            updates.put("common.ALLTYPES_NAME", req.newName());
            entity.setName(req.newName());
        }
        if (req.description() != null) {
            updates.put("common.ALLTYPES_DESCRIPTION", req.description());
            entity.setDescription(req.description());
        }

        if (!updates.isEmpty()) {
            kepwareClient.getAndPut(updates, itemPath);
        }

        return SignalGroupResponse.from(groupRepository.save(entity));
    }

    @Transactional
    public void delete(Long id) {
        SignalGroupEntity entity = findEntity(id);
        List<SignalEntity> signals = signalRepository.findByGroupId(id);
        for (SignalEntity signal : signals) {
            ioTGatewayService.unbindSignalFromGateway(signal);
        }
        kepwareClient.deleteIfExists(buildTagGroupItemPath(entity));
        signalRepository.deleteAll(signals);
        groupRepository.delete(entity);
    }

    public SignalGroupEntity findEntity(Long id) {
        return groupRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("SignalGroup not found: " + id));
    }

    public String[] buildTagGroupsCollectionPath(DeviceEntity device, SignalGroupEntity parentGroup) {
        List<String> segments = new ArrayList<>();
        segments.add(CHANNELS);
        segments.add(device.getChannel().getName());
        segments.add(DEVICES);
        segments.add(device.getName());
        for (String groupName : KepwareNameHelper.buildGroupChain(parentGroup)) {
            segments.add(TAG_GROUPS);
            segments.add(groupName);
        }
        segments.add(TAG_GROUPS);
        return segments.toArray(String[]::new);
    }

    public String[] buildTagGroupItemPath(SignalGroupEntity group) {
        List<String> segments = new ArrayList<>();
        segments.add(CHANNELS);
        segments.add(group.getDevice().getChannel().getName());
        segments.add(DEVICES);
        segments.add(group.getDevice().getName());
        for (String groupName : KepwareNameHelper.buildGroupChain(group)) {
            segments.add(TAG_GROUPS);
            segments.add(groupName);
        }
        return segments.toArray(String[]::new);
    }
}
