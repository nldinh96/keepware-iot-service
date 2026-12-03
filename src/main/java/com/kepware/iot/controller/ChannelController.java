package com.kepware.iot.controller;

import com.kepware.iot.dto.ChannelDtos.*;
import com.kepware.iot.service.ChannelService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/channels")
public class ChannelController {

    private final ChannelService channelService;

    public ChannelController(ChannelService channelService) {
        this.channelService = channelService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ChannelResponse create(@Valid @RequestBody CreateChannelRequest request) {
        return channelService.create(request);
    }

    @GetMapping
    public List<ChannelResponse> list() {
        return channelService.list();
    }

    @GetMapping("/{id}")
    public ChannelResponse get(@PathVariable Long id) {
        return channelService.get(id);
    }

    @PutMapping("/{id}")
    public ChannelResponse update(@PathVariable Long id, @Valid @RequestBody UpdateChannelRequest request) {
        return channelService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        channelService.delete(id);
    }
}
