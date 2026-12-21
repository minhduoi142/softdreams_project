package com.Minh.backend.service;

import com.Minh.backend.dto.request.SimulatorSendRequest;
import com.Minh.backend.dto.response.SimulatorSendResponse;

public interface SimulatorService {

    SimulatorSendResponse signAndSend(SimulatorSendRequest request);
}
