import axiosClient from './axiosClient';
import type { SimulatorSendRequest, SimulatorSendResponse } from '../types/simulator.types';

/**
 * Service gọi Simulator API ở Backend để ký HMAC hộ và bắn giả lập webhook.
 */
export const simulatorService = {
  signAndSend: async (payload: SimulatorSendRequest): Promise<SimulatorSendResponse> => {
    const response = await axiosClient.post<SimulatorSendResponse, SimulatorSendRequest>(
      '/simulator/sign-and-send',
      payload
    );
    return response.data;
  },
};
