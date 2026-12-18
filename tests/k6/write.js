// 쓰기 경로 부하와 정합성: 주문 · 환전 · 주문 중 계좌 조회 + 같은 계좌 동시 매도 · 같은 키 재전송
// (실행: k6 run -e EMAIL=... -e PASSWORD=... [-e RATE=5 -e DURATION=2m -e CHECK_START=2m30s] tests/k6/write.js)
// 검사 구간은 CHECK_START 에 시작해 부하 구간(DURATION)이 끝난 뒤여야 함
// 측정용 계정 하나로 계좌 둘을 만듦. 부하 계좌는 주문 · 환전, 검사 계좌는 끝의 동시 매도 · 같은 키 매수만
import http from 'k6/http';
import { check, sleep } from 'k6';
import { randomBytes } from 'k6/crypto';
import { Counter, Trend } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://localhost:8070';
const EMAIL = __ENV.EMAIL;
const PASSWORD = __ENV.PASSWORD;
// -e HOST=ggeolmuse.com 이면 Host 헤더를 붙임
const HOST = __ENV.HOST || '';
const SYMBOL = __ENV.SYMBOL || 'AAPL';

// 부하 구간(주문 · 환전 · 조회를 초당 정한 수로)
const RATE = Number(__ENV.RATE || 5);
const READ_RATE = Number(__ENV.READ_RATE || RATE);
const EXCHANGE_RATE = Number(__ENV.EXCHANGE_RATE || 1);
const DURATION = __ENV.DURATION || '2m';
const MAX_VUS = Number(__ENV.MAX_VUS || 50);

// 검사 구간(부하가 끝난 뒤 따로)
const POOL = Number(__ENV.POOL || 200);
const HELD = Number(__ENV.HELD || 5);
const SELLERS = Number(__ENV.SELLERS || 10);
const SAME_KEY = Number(__ENV.SAME_KEY || 5);
const DEPOSIT_KRW = Number(__ENV.DEPOSIT_KRW || 100000000);
const CHECK_START = __ENV.CHECK_START || '2m30s';

const durBuy = new Trend('dur_buy', true);
const durSell = new Trend('dur_sell', true);
const durExchange = new Trend('dur_exchange', true);
const durBalance = new Trend('dur_balance', true);
const durHoldings = new Trend('dur_holdings', true);

// 4xx 업무 거절(잔액 · 매도 가능 수량 부족 등)은 오류와 따로 셈
const rejected = new Counter('business_rejected');
const throttled = new Counter('rate_limited');
const serverErrors = new Counter('server_errors');
const sellAccepted = new Counter('same_sell_accepted');
const sellRejected = new Counter('same_sell_rejected');

export const options = {
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
  scenarios: {
    orders: {
      executor: 'constant-arrival-rate', exec: 'orders',
      rate: RATE, timeUnit: '1s', duration: DURATION, preAllocatedVUs: 10, maxVUs: MAX_VUS,
    },
    exchanges: {
      executor: 'constant-arrival-rate', exec: 'exchanges',
      rate: EXCHANGE_RATE, timeUnit: '1s', duration: DURATION, preAllocatedVUs: 2, maxVUs: MAX_VUS,
    },
    reads: {
      executor: 'constant-arrival-rate', exec: 'reads',
      rate: READ_RATE, timeUnit: '1s', duration: DURATION, preAllocatedVUs: 10, maxVUs: MAX_VUS,
    },
    same_sell: {
      executor: 'per-vu-iterations', exec: 'sameAccountSell',
      vus: SELLERS, iterations: 1, startTime: CHECK_START, maxDuration: '1m',
    },
    same_key: {
      executor: 'per-vu-iterations', exec: 'sameKeyBuy',
      vus: SAME_KEY, iterations: 1, startTime: CHECK_START, maxDuration: '1m',
    },
  },
  thresholds: {
    server_errors: ['count<1'],
    checks: ['rate==1'],
  },
};

// 중복 요청 키(UUID v4 꼴)
function uuidv4() {
  const b = new Uint8Array(randomBytes(16));
  b[6] = (b[6] & 0x0f) | 0x40;
  b[8] = (b[8] & 0x3f) | 0x80;
  const hex = Array.from(b, (x) => x.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

function headers(token, key) {
  return Object.assign(
    { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    HOST ? { Host: HOST } : {},
    key ? { 'Idempotency-Key': key } : {},
  );
}

function send(method, path, token, body, endpoint, key) {
  return http.request(method, `${BASE}${path}`, body ? JSON.stringify(body) : null,
    { headers: headers(token, key), tags: { endpoint, name: endpoint } });
}

// 정상 / 업무 거절 / 상한 / 서버 오류
function classify(res, trend) {
  trend.add(res.timings.duration);
  if (res.status === 429) throttled.add(1);
  else if (res.status >= 500) serverErrors.add(1);
  else if (res.status >= 400) rejected.add(1);
  return res.status;
}

function must(res, what) {
  if (res.status >= 300) {
    throw new Error(`${what} 실패: ${res.status} ${res.body}`);
  }
  return res.json();
}

function holdingQuantity(token, accountId) {
  const rows = must(send('GET', `/api/portfolio/account/${accountId}`, token, null, 'holdings'), '보유 조회');
  const row = rows.find((r) => r.symbol === SYMBOL);
  return row ? Number(row.totalQuantity) : 0;
}

// 매수 정산(대기 → 완료)이 끝나 보유에 잡힐 때까지
function waitHolding(token, accountId, expected) {
  for (let i = 0; i < 60; i++) {
    if (holdingQuantity(token, accountId) >= expected) return;
    sleep(1);
  }
  throw new Error(`계좌 ${accountId} 보유가 ${expected} 에 닿지 않음`);
}

function openAccount(token, name, rate, tradeDate, shares) {
  const account = must(send('POST', '/api/accounts', token, { accountName: name, commissionRate: 0.001 }, 'account'), '계좌 생성');
  must(send('POST', `/api/accounts/${account.id}/deposit`, token, { krwAmount: DEPOSIT_KRW }, 'deposit', uuidv4()), '입금');
  must(send('POST', `/api/accounts/${account.id}/exchange`, token,
    { fromCurrency: 'KRW', toCurrency: 'USD', originalAmount: DEPOSIT_KRW / 2, exchangeRate: rate }, 'exchange', uuidv4()), '환전');
  if (shares > 0) {
    must(send('POST', '/api/trade/buy', token,
      { accountId: String(account.id), symbol: SYMBOL, quantity: shares, tradeDate, priceType: 'CLOSE' }, 'buy', uuidv4()), '보유 매수');
    waitHolding(token, account.id, shares);
  }
  return account.id;
}

export function setup() {
  if (!EMAIL || !PASSWORD) {
    throw new Error('EMAIL · PASSWORD 가 없음(측정용 계정)');
  }
  const login = http.post(`${BASE}/api/auth/login`, JSON.stringify({ email: EMAIL, password: PASSWORD }),
    { headers: Object.assign({ 'Content-Type': 'application/json' }, HOST ? { Host: HOST } : {}) });
  const token = must(login, '로그인').accessToken;

  // 체결일은 -e TRADE_DATE, 없으면 최근 2주 일봉의 마지막 날(종가 체결)
  let tradeDate = __ENV.TRADE_DATE;
  if (!tradeDate) {
    const to = new Date();
    const from = new Date(to.getTime() - 14 * 86400000);
    const day = (d) => d.toISOString().slice(0, 10);
    const candles = must(send('GET', `/api/market/ohlc/${SYMBOL}/range?startDate=${day(from)}&endDate=${day(to)}`, token, null, 'ohlc'), '일봉');
    tradeDate = candles.map((c) => c.date).sort().pop();
    if (!tradeDate) throw new Error(`${SYMBOL} 최근 2주 일봉이 없음(-e TRADE_DATE 로 정함)`);
  }

  const rate = Number(must(send('GET', '/api/accounts/exchange-rates/current', token, null, 'rate'), '환율'));
  const tag = Date.now().toString(36).slice(-6);
  const loadAccount = openAccount(token, `k6 부하 ${tag}`, rate, tradeDate, POOL);
  const checkAccount = openAccount(token, `k6 검사 ${tag}`, rate, tradeDate, HELD);

  return { token, tradeDate, rate, loadAccount, checkAccount, sameKey: uuidv4() };
}

// 부하 계좌에 1주씩 사거나 팜(반반, 매도는 미리 산 몫에서)
export function orders(data) {
  const side = Math.random() < 0.5 ? 'buy' : 'sell';
  const order = { accountId: String(data.loadAccount), symbol: SYMBOL, quantity: 1, tradeDate: data.tradeDate, priceType: 'CLOSE' };
  const res = send('POST', `/api/trade/${side}`, data.token, order, side, uuidv4());
  classify(res, side === 'buy' ? durBuy : durSell);
}

// 부하 계좌의 원화 일부를 달러로
export function exchanges(data) {
  const res = send('POST', `/api/accounts/${data.loadAccount}/exchange`, data.token,
    { fromCurrency: 'KRW', toCurrency: 'USD', originalAmount: 10000, exchangeRate: data.rate }, 'exchange', uuidv4());
  classify(res, durExchange);
}

// 주문이 몰리는 동안 계좌 화면(잔액은 user, 보유는 trade)
export function reads(data) {
  classify(send('GET', `/api/accounts/${data.loadAccount}/balance`, data.token, null, 'balance'), durBalance);
  classify(send('GET', `/api/portfolio/account/${data.loadAccount}`, data.token, null, 'holdings'), durHoldings);
}

function checkOrder(data) {
  return { accountId: String(data.checkAccount), symbol: SYMBOL, quantity: 1, tradeDate: data.tradeDate, priceType: 'CLOSE' };
}

// 검사 계좌 HELD 주를 SELLERS 명이 1주씩 동시에 매도(HELD 번만 받고 나머지는 매도 가능 수량 부족)
export function sameAccountSell(data) {
  const res = send('POST', '/api/trade/sell', data.token, checkOrder(data), 'same_sell', uuidv4());
  if (res.status === 200) sellAccepted.add(1);
  else if (res.status === 400) sellRejected.add(1);
  else if (res.status >= 500) serverErrors.add(1);
  check(res, { '동시 매도는 200 또는 400': (r) => r.status === 200 || r.status === 400 });
}

// 검사 계좌에 같은 키 1주 매수를 VU 마다 동시에(모두 200, 체결은 한 줄)
export function sameKeyBuy(data) {
  const res = send('POST', '/api/trade/buy', data.token, checkOrder(data), 'same_key', data.sameKey);
  if (res.status >= 500) serverErrors.add(1);
  check(res, { '같은 키 매수는 200': (r) => r.status === 200 });
}

// 검사 계좌의 체결 줄 · 보유가 맞는지(매수는 보유 매수 1 + 같은 키 1, 매도 수량 합 = HELD 를 넘지 않음)
export function teardown(data) {
  // 같은 키 매수의 정산까지
  sleep(10);
  const rows = [];
  for (let page = 0; page < 50; page++) {
    const chunk = must(send('GET', `/api/trade-history/history?page=${page}&size=100`, data.token, null, 'history'), '체결 내역');
    rows.push(...chunk.filter((r) => r.accountId === data.checkAccount));
    if (chunk.length < 100) break;
  }
  const buys = rows.filter((r) => r.tradeType === 'BUY' && r.status !== 'CANCELLED');
  const sold = rows.filter((r) => r.tradeType === 'SELL' && r.status !== 'CANCELLED')
    .reduce((sum, r) => sum + Number(r.quantity), 0);
  const held = holdingQuantity(data.token, data.checkAccount);
  console.log(`검사 계좌 ${data.checkAccount}: 매수 줄 ${buys.length}, 매도 수량 ${sold}, 남은 보유 ${held}`);
  check(null, {
    '같은 키 매수는 체결 한 줄': () => buys.length === 2,
    '동시 매도가 보유를 넘지 않음': () => sold <= HELD,
    '보유 = 산 수량 - 판 수량': () => held === HELD + 1 - sold,
  });
}
