package com.gatekeep.checkin.application.port;

import com.gatekeep.checkin.domain.model.CheckinDevice;

public interface RevokeDeviceUseCase {
    CheckinDevice revokeDevice(RevokeDeviceCommand command);
}
