package com.gatekeep.checkin.application.port;

public interface RegisterDeviceUseCase {
    RegisteredDevice registerDevice(RegisterDeviceCommand command);
}
