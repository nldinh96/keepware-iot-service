package com.kepware.iot.controller;

import com.kepware.iot.dto.SignalGroupDtos.*;
import com.kepware.iot.service.SignalGroupService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/signal-groups")
public class SignalGroupController {

    private final SignalGroupService groupService;

    public SignalGroupController(SignalGroupService groupService) {
        this.groupService = groupService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SignalGroupResponse create(@Valid @RequestBody CreateSignalGroupRequest request) {
        return groupService.create(request);
    }

    @GetMapping
    public List<SignalGroupResponse> listByDevice(@RequestParam Long deviceId) {
        return groupService.listByDevice(deviceId);
    }

    @PutMapping("/{id}")
    public SignalGroupResponse update(@PathVariable Long id, @Valid @RequestBody UpdateSignalGroupRequest request) {
        return groupService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        groupService.delete(id);
    }
}
