import { useCallback, useState } from 'react';
import { simulatorService } from '../services/simulatorService';
import type { SimulatorSendRequest, SimulatorSendResponse } from '../types/simulator.types';

export interface UseWebhookSimulatorResult {
  sending: boolean;
  result: SimulatorSendResponse | null;
  error: string | null;
  sendSimulation: (payload: SimulatorSendRequest) => Promise<void>;
}

/**
 * Custom hook quản lý thao tác giả lập ký & gửi webhook từ Dashboard.
 */
export const useWebhookSimulator = (): UseWebhookSimulatorResult => {
  const [sending, setSending] = useState<boolean>(false);
  const [result, setResult] = useState<SimulatorSendResponse | null>(null);
  const [error, setError] = useState<string | null>(null);

  const sendSimulation = useCallback(async (payload: SimulatorSendRequest): Promise<void> => {
    setSending(true);
    setError(null);
    try {
      const response = await simulatorService.signAndSend(payload);
      setResult(response);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to send simulated webhook');
    } finally {
      setSending(false);
    }
  }, []);

  return {
    sending,
    result,
    error,
    sendSimulation,
  };
};
