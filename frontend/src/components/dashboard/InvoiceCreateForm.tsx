import { FormEvent, useState } from 'react';
import type { CreateInvoiceRequest } from '../../types/invoice.types';

interface InvoiceCreateFormProps {
  creating: boolean;
  submitError?: string | null;
  onCreate: (payload: CreateInvoiceRequest) => Promise<boolean>;
}

export function InvoiceCreateForm({ creating, submitError = null, onCreate }: InvoiceCreateFormProps) {
  const [invoiceCode, setInvoiceCode] = useState<string>('INV-2026-001');
  const [customerName, setCustomerName] = useState<string>('Nguyen Van A');
  const [totalAmount, setTotalAmount] = useState<string>('1000000');
  const [validationError, setValidationError] = useState<string | null>(null);

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const numericAmount = Number(totalAmount);
    if (!invoiceCode.trim() || !customerName.trim() || Number.isNaN(numericAmount) || numericAmount <= 0) {
      setValidationError('Vui lòng nhập đầy đủ mã hóa đơn, tên khách hàng và số tiền > 0.');
      return;
    }

    setValidationError(null);
    const success = await onCreate({
      invoiceCode: invoiceCode.trim(),
      customerName: customerName.trim(),
      totalAmount: numericAmount,
    });

    if (success) {
      const nextSuffix = Math.floor(100 + Math.random() * 900);
      setInvoiceCode(`INV-2026-${nextSuffix}`);
    }
  };

  return (
    <section className="card">
      <h2>Tạo Hóa đơn mẫu</h2>
      <form onSubmit={(e) => void handleSubmit(e)} className="form-grid">
        <label className="field">
          <span>Mã hóa đơn</span>
          <input
            type="text"
            value={invoiceCode}
            onChange={(e) => setInvoiceCode(e.target.value)}
            placeholder="INV-2026-001"
            required
          />
        </label>

        <label className="field">
          <span>Khách hàng</span>
          <input
            type="text"
            value={customerName}
            onChange={(e) => setCustomerName(e.target.value)}
            placeholder="Nguyen Van A"
            required
          />
        </label>

        <label className="field">
          <span>Tổng tiền (VND)</span>
          <input
            type="number"
            min="1"
            step="0.01"
            value={totalAmount}
            onChange={(e) => setTotalAmount(e.target.value)}
            required
          />
        </label>

        {validationError && <p className="error-text">{validationError}</p>}
        {submitError && <p className="error-text">{submitError}</p>}

        <button type="submit" disabled={creating} className="btn btn-primary">
          {creating ? 'Đang tạo...' : 'Tạo hóa đơn'}
        </button>
      </form>
    </section>
  );
}
