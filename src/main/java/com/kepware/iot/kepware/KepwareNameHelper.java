package com.kepware.iot.kepware;

import com.kepware.iot.domain.entity.DeviceEntity;
import com.kepware.iot.domain.entity.SignalGroupEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class KepwareNameHelper {

    private KepwareNameHelper() {}

    public static void validateKepwareName(String name, String fieldLabel) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(fieldLabel + " must not be blank");
        }
        if (name.startsWith("_") || Character.isWhitespace(name.charAt(0))) {
            throw new IllegalArgumentException(fieldLabel + " cannot start with '_' or whitespace: " + name);
        }
        if (name.contains(".") || name.contains("\"") || name.contains("@")) {
            throw new IllegalArgumentException(fieldLabel + " cannot contain '.', '\"', or '@': " + name);
        }
    }

    public static List<String> buildGroupChain(SignalGroupEntity group) {
        if (group == null) {
            return List.of();
        }
        List<String> chain = new ArrayList<>();
        SignalGroupEntity current = group;
        while (current != null) {
            chain.add(current.getName());
            current = current.getParentGroup();
        }
        Collections.reverse(chain);
        return chain;
    }

    public static String buildFullTagPath(DeviceEntity device, SignalGroupEntity group, String signalName) {
        List<String> parts = new ArrayList<>();
        parts.add(device.getChannel().getName());
        parts.add(device.getName());
        parts.addAll(buildGroupChain(group));
        parts.add(signalName);
        return String.join(".", parts);
    }

    public static String toIoTItemName(String fullTagPath) {
        String normalized = fullTagPath.replace('.', '_');
        while (normalized.startsWith("_")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }
}
