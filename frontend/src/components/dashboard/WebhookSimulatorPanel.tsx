import { FormEvent, useState } from 'react';
import type { SimulatorSendRequest, SimulatorSendResponse } from '../../types/simulator.types';
import type { PaymentProvider } from '../../types/webhook.types';
import { generateEventId } from '../../utils/formatters';

interface WebhookSimulatorPanelProps {
  sending: boolean;
  result: SimulatorSendResponse | null;
  error: string | null;
  onSend: (payload: SimulatorSendRequest) => Promise<void>;
}

export function WebhookSimulatorPanel({
  sending,
  result,
  error,
  onSend,
}: WebhookSimulatorPanelProps) {
  const [provider, setProvider] = useState<PaymentProvider>('SEPAY');
  const [eventId, setEventId] = useState<string>(() => generateEventId('sim'));
  const [invoiceCode, setInvoiceCode] = useState<string>('INV-2026-001');
  const [amount, setAmount] = useState<string>('500000');
  const [transactionRef, setTransactionRef] = useState<string>('FT-SIM-001');
  const [invalidSignature, setInvalidSignature] = useState<boolean>(false);
  const [expiredTimestamp, setExpiredTimestamp] = useState<boolean>(false);
  const [sendCount, setSendCount] = useState<number>(1);

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const numericAmount = Number(amount);
    await onSend({
      provider,
      eventId: eventId.trim(),
      invoiceCode: invoiceCode.trim(),
      amount: Number.isNaN(numericAmount) ? 0 : numericAmount,
      transactionRef: transactionRef.trim() || undefined,
      invalidSignature,
      expiredTimestamp,
      sendCount,
    });
  };

  return (
    <section className="card">
      <h2>Giả lập ký &amp; bắn Webhook</h2>
      <form onSubmit={(e) => void handleSubmit(e)} className="form-grid">
        <div className="field-row">
          <label className="field">
            <span>Cổng thanh toán</span>
            <select
              value={provider}
              onChange={(e) => setProvider(e.target.value as PaymentProvider)}
            >
              <option value="SEPAY">SEPAY</option>
              <option value="PAYOS">PAYOS</option>
            </select>
          </label>

          <label className="field">
            <span>Số lần gửi (test trùng)</span>
            <input
              type="number"
              min={1}
              max={5}
              value={sendCount}
              onChange={(e) => setSendCount(Number(e.target.value))}
            />
          </label>
        </div>

        <div className="field">
          <span>X-Event-Id (giữ nguyên để test Idempotency)</span>
          <div className="inline-group">
            <input
              type="text"
              value={eventId}
              onChange={(e) => setEventId(e.target.value)}
              required
            />
            <button
              type="button"
              className="btn btn-secondary"
              onClick={() => setEventId(generateEventId('sim'))}
            >
              Sinh ID mới
            </button>
          </div>
        </div>

        <div className="field-row">
          <label className="field">
            <span>Mã hóa đơn đích</span>
            <input
              type="text"
              value={invoiceCode}
              onChange={(e) => setInvoiceCode(e.target.value)}
              required
            />
          </label>

          <label className="field">
            <span>Số tiền thanh toán</span>
            <input
              type="number"
              step="0.01"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              required
            />
          </label>
        </div>

        <label className="field">
          <span>Mã giao dịch ngân hàng (transactionRef)</span>
          <input
            type="text"
            value={transactionRef}
            onChange={(e) => setTransactionRef(e.target.value)}
          />
        </label>

        <div className="checkbox-row">
          <label className="checkbox-item">
            <input
              type="checkbox"
              checked={invalidSignature}
              onChange={(e) => setInvalidSignature(e.target.checked)}
            />
            <span>Giả lập sai chữ ký (401)</span>
          </label>

          <label className="checkbox-item">
            <input
              type="checkbox"
              checked={expiredTimestamp}
              onChange={(e) => setExpiredTimestamp(e.target.checked)}
            />
            <span>Giả lập Timestamp quá hạn &gt;300s (401)</span>
          </label>
        </div>

        <button type="submit" disabled={sending} className="btn btn-primary">
          {sending ? 'Đang gửi...' : 'Ký HMAC & Gửi Webhook'}
        </button>
      </form>

      {error && <p className="error-text">{error}</p>}

      {result && (
        <div className="sim-result">
          <div className="sim-meta">
            <span><strong>Provider:</strong> {result.provider}</span>
            <span><strong>Timestamp:</strong> {result.generatedTimestamp}</span>
          </div>
          <p className="mono-small">
            <strong>Signature:</strong> {result.generatedSignature}
          </p>
          <ul className="attempt-list">
            {result.attempts.map((attempt) => (
              <li key={attempt.attemptNumber} className="attempt-item">
                <strong>Lần #{attempt.attemptNumber}</strong> — HTTP {attempt.httpStatus} —{' '}
                {attempt.ackStatus ?? 'REJECTED'} ({attempt.duplicate ? 'DUPLICATE' : 'NEW'}):{' '}
                {attempt.message}
              </li>
            ))}
          </ul>
        </div>
      )}
    </section>
  );
}
