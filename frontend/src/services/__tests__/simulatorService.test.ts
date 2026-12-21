import { describe, it, expect, vi } from 'vitest';
import axiosClient from '../axiosClient';
import { simulatorService } from '../simulatorService';
import type { ApiResponse } from '../../types/api.types';
import type { SimulatorSendRequest, SimulatorSendResponse } from '../../types/simulator.types';

describe('simulatorService', () => {
  it('signAndSend posts request and returns SimulatorSendResponse', async () => {
    const request: SimulatorSendRequest = {
      provider: 'PAYOS',
      eventId: 'evt-sim-1',
      invoiceCode: 'INV-1',
      amount: 50000,
      invalidSignature: false,
      expiredTimestamp: false,
      sendCount: 2,
    };

    const mockResponse: SimulatorSendResponse = {
      provider: 'PAYOS',
      eventId: 'evt-sim-1',
      generatedTimestamp: '1797405000',
      generatedSignature: 'abcdef',
      attempts: [
        {
          attemptNumber: 1,
          httpStatus: 202,
          message: 'Webhook accepted for asynchronous processing',
          ackStatus: 'ACCEPTED',
          duplicate: false,
        },
        {
          attemptNumber: 2,
          httpStatus: 202,
          message: 'Duplicate webhook ignored',
          ackStatus: 'DUPLICATE_IGNORED',
          duplicate: true,
        },
      ],
    };

    const postSpy = vi.spyOn(axiosClient, 'post').mockResolvedValueOnce({
      status: 200,
      message: 'Simulation executed',
      data: mockResponse,
      timestamp: '2026-12-16T07:00:00.000Z',
      errors: null,
    } satisfies ApiResponse<SimulatorSendResponse>);

    const result = await simulatorService.signAndSend(request);

    expect(postSpy).toHaveBeenCalledWith('/simulator/sign-and-send', request);
    expect(result.attempts).toHaveLength(2);
    expect(result.attempts[1].duplicate).toBe(true);
  });
});
