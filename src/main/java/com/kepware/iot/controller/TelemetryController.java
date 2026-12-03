package com.kepware.iot.controller;

import com.kepware.iot.domain.entity.WriteCommandLogEntity;
import com.kepware.iot.dto.TelemetryDtos.*;
import com.kepware.iot.service.TelemetryReadWriteService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/telemetry")
public class TelemetryController {

    private final TelemetryReadWriteService telemetryService;

    public TelemetryController(TelemetryReadWriteService telemetryService) {
        this.telemetryService = telemetryService;
    }

    @GetMapping("/history")
    public List<TelemetryPointDto> history(
            @RequestParam(required = false) String measurement,
            @RequestParam(required = false) String tagPath,
            @RequestParam(required = false) String start,
            @RequestParam(required = false) String stop
    ) {
        return telemetryService.queryHistory(measurement, tagPath, start, stop);
    }

    @GetMapping("/live")
    public LiveReadResponse liveRead(
            @RequestParam(required = false) List<Long> signalIds,
            @RequestParam(required = false) List<String> tagPaths
    ) {
        return telemetryService.liveRead(signalIds, tagPaths);
    }

    @GetMapping("/browse")
    public Map<String, Object> browse() {
        return telemetryService.browseGatewayTags();
    }

    @PostMapping("/write")
    public WriteTagResponse write(@Valid @RequestBody WriteTagRequest request) {
        return telemetryService.writeTag(request);
    }

    @GetMapping("/write-logs")
    public List<WriteCommandLogEntity> writeLogs() {
        return telemetryService.recentWriteLogs();
    }
}
