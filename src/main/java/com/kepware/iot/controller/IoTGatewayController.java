package com.kepware.iot.controller;

import com.kepware.iot.domain.AgentType;
import com.kepware.iot.dto.IoTGatewayDtos.*;
import com.kepware.iot.service.IoTGatewayService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/iot-gateway")
public class IoTGatewayController {

    private final IoTGatewayService ioTGatewayService;

    public IoTGatewayController(IoTGatewayService ioTGatewayService) {
        this.ioTGatewayService = ioTGatewayService;
    }

    @PostMapping("/setup-defaults")
    public SetupDefaultGatewayResponse setupDefaults() {
        return ioTGatewayService.setupDefaultAgents();
    }

    @PostMapping("/mqtt-clients")
    public IoTGatewayAgentResponse configureMqttClient(@Valid @RequestBody ConfigureMqttAgentRequest request) {
        return ioTGatewayService.configureMqttAgent(request);
    }

    @PostMapping("/rest-servers")
    public IoTGatewayAgentResponse configureRestServer(@Valid @RequestBody ConfigureRestServerRequest request) {
        return ioTGatewayService.configureRestServer(request);
    }

    @GetMapping("/agents")
    public List<IoTGatewayAgentResponse> listAgents() {
        return ioTGatewayService.listAgents();
    }

    @GetMapping("/kepware/mqtt-clients")
    public List<Map<String, Object>> listKepwareMqttClients() {
        return ioTGatewayService.listKepwareMqttClients();
    }

    @GetMapping("/kepware/rest-servers")
    public List<Map<String, Object>> listKepwareRestServers() {
        return ioTGatewayService.listKepwareRestServers();
    }

    @PostMapping("/items")
    public RegisterGatewayTagResponse registerTag(@Valid @RequestBody RegisterGatewayTagRequest request) {
        return ioTGatewayService.registerTag(request);
    }

    @GetMapping("/items")
    public List<Map<String, Object>> listAgentItems(
            @RequestParam String agentName,
            @RequestParam(required = false) AgentType agentType
    ) {
        return ioTGatewayService.listAgentItems(agentName, agentType);
    }

    @DeleteMapping("/items")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unregisterTag(
            @RequestParam String agentName,
            @RequestParam(required = false) AgentType agentType,
            @RequestParam(required = false) Long signalId,
            @RequestParam(required = false) String fullTagPath,
            @RequestParam(required = false) String itemName
    ) {
        ioTGatewayService.unregisterTag(agentName, agentType, signalId, fullTagPath, itemName);
    }
}
