package com.kepware.iot.controller;

import com.kepware.iot.dto.SignalDtos.*;
import com.kepware.iot.service.SignalService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/signals")
public class SignalController {

    private final SignalService signalService;

    public SignalController(SignalService signalService) {
        this.signalService = signalService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SignalResponse create(@Valid @RequestBody CreateSignalRequest request) {
        return signalService.create(request);
    }

    @GetMapping
    public List<SignalResponse> listByDevice(@RequestParam Long deviceId) {
        return signalService.listByDevice(deviceId);
    }

    @GetMapping("/{id}")
    public SignalResponse get(@PathVariable Long id) {
        return signalService.get(id);
    }

    @PutMapping("/{id}")
    public SignalResponse update(@PathVariable Long id, @Valid @RequestBody UpdateSignalRequest request) {
        return signalService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        signalService.delete(id);
    }
}
