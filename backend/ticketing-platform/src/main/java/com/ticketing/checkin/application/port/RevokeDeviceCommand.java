package com.ticketing.checkin.application.port;

import java.util.UUID;

/** {@code actor} is the verified-JWT email (compatibility); {@code actorUserId} the stable account id, null when none could be verified. */
public record RevokeDeviceCommand(UUID deviceId, String actor, UUID actorUserId) {

    public RevokeDeviceCommand(UUID deviceId, String actor) {
        this(deviceId, actor, null);
    }
}
