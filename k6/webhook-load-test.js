import http from 'k6/http';
import crypto from 'k6/crypto';
import { check, sleep } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const ADMIN_USERNAME = __ENV.ADMIN_USERNAME || 'admin';
const ADMIN_PASSWORD = __ENV.ADMIN_PASSWORD || 'Admin@123';
const PROVIDER = (__ENV.PROVIDER || 'sepay').toLowerCase();
const SECRET_KEY = __ENV.WEBHOOK_SECRET || 'sepay-dev-secret-key-change-me';
const TX_AMOUNT = Number(__ENV.TX_AMOUNT || 1000);

const ingestionDuration = new Trend('webhook_ingestion_duration_ms', true);
const acceptedEvents = new Counter('webhook_accepted_total');
const duplicateEvents = new Counter('webhook_duplicate_ignored_total');

const vuSentEventIds = [];
const SHARED_DUP_EVENT_ID = `evt_k6_shared_dup_${Date.now()}`;

export const options = {
  vus: Number(__ENV.K6_VUS || 100),
  duration: __ENV.K6_DURATION || '30s',
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<30'],
    checks: ['rate>0.99'],
  },
};

export function setup() {
  const loginRes = http.post(
    `${BASE_URL}/api/v1/auth/login`,
    JSON.stringify({
      username: ADMIN_USERNAME,
      password: ADMIN_PASSWORD,
    }),
    {
      headers: { 'Content-Type': 'application/json' },
    }
  );

  check(loginRes, {
    'setup: admin login succeeded (200)': (r) => r.status === 200,
  });

  const accessToken = loginRes.json('data.accessToken');
  const invoiceCode = `INV-K6-${Date.now()}`;
  const payload = JSON.stringify({
    invoiceCode,
    customerName: 'k6 Load Benchmark',
    totalAmount: 100000000.0,
  });

  const res = http.post(`${BASE_URL}/api/v1/invoices`, payload, {
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  check(res, {
    'setup: created benchmark invoice (201)': (r) => r.status === 201,
  });

  return { invoiceCode };
}

export default function (data) {
  const isDuplicateSample = Math.random() < 0.3;
  let eventId;

  if (isDuplicateSample) {
    eventId =
      vuSentEventIds.length > 0
        ? vuSentEventIds[Math.floor(Math.random() * vuSentEventIds.length)]
        : SHARED_DUP_EVENT_ID;
  } else {
    eventId = `evt_k6_${__VU}_${__ITER}_${Date.now()}_${Math.floor(Math.random() * 100000)}`;
    if (vuSentEventIds.length < 50) {
      vuSentEventIds.push(eventId);
    }
  }

  const timestamp = String(Math.floor(Date.now() / 1000));
  const rawBody = JSON.stringify({
    invoiceCode: data.invoiceCode,
    amount: TX_AMOUNT,
    transactionRef: `FT-K6-${__VU}-${__ITER}`,
  });

  const signature = crypto.hmac('sha256', SECRET_KEY, `${timestamp}.${rawBody}`, 'hex');

  const res = http.post(`${BASE_URL}/api/v1/webhooks/${PROVIDER}`, rawBody, {
    headers: {
      'Content-Type': 'application/json',
      'X-Event-Id': eventId,
      'X-Timestamp': timestamp,
      'X-Signature': signature,
    },
  });

  ingestionDuration.add(res.timings.duration);

  const ok = check(res, {
    'status is 202 Accepted': (r) => r.status === 202,
    'valid ApiResponse ackStatus': (r) => {
      try {
        const body = r.json();
        return (
          body &&
          body.status === 202 &&
          body.data &&
          (body.data.ackStatus === 'ACCEPTED' || body.data.ackStatus === 'DUPLICATE_IGNORED')
        );
      } catch (_err) {
        return false;
      }
    },
  });

  if (ok) {
    const ackStatus = res.json('data.ackStatus');
    if (ackStatus === 'ACCEPTED') {
      acceptedEvents.add(1);
    } else if (ackStatus === 'DUPLICATE_IGNORED') {
      duplicateEvents.add(1);
    }
  }

  sleep(0.05);
}

export function teardown(data) {
  sleep(2);
  const res = http.get(`${BASE_URL}/api/v1/invoices?page=0&size=20&sortBy=createdAt&sortDir=desc`);
  if (res.status === 200) {
    const content = res.json('data.content') || [];
    const invoice = content.find((item) => item.invoiceCode === data.invoiceCode);
    if (invoice) {
      console.log(
        `[k6 teardown] Invoice=${invoice.invoiceCode} status=${invoice.status} paidAmount=${invoice.paidAmount} version=${invoice.version}`
      );
    }
  }
  console.log(
    `[k6 teardown] Verify DB consistency: SELECT i.invoice_code, i.paid_amount, COALESCE(SUM(pt.amount),0) AS tx_sum FROM invoices i LEFT JOIN payment_transactions pt ON pt.invoice_id = i.id WHERE i.invoice_code = '${data.invoiceCode}' GROUP BY i.id;`
  );
}
