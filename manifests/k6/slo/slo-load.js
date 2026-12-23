import exec from 'k6/execution';
import http from 'k6/http';
import { Counter, Trend } from 'k6/metrics';
import { baseUrl, destinationUrl, positiveInteger } from './slo-config.js';

const base = baseUrl();
const destination = destinationUrl();
const seedCount = positiveInteger('SEED_COUNT', 100);
const peak = positiveInteger('PEAK_RPS', 200);

if (peak > 200 || peak % 20 !== 0) {
  throw new Error('PEAK_RPS must be a multiple of 20, at most 200');
}

const rampUp = positiveInteger('RAMP_UP_SECONDS', 120);
const steady = positiveInteger('STEADY_SECONDS', 720);
const rampDown = positiveInteger('RAMP_DOWN_SECONDS', 60);
const readVUs = positiveInteger('READ_VUS', 250);
const writeVUs = positiveInteger('WRITE_VUS', 25);

// 방문 1건은 HTTP 요청 4건, 링크 생성 1건은 HTTP 요청 1건이다.
// 업무 비율 95:5를 유지하면서 전체 HTTP 요청률을 PEAK_RPS에 맞춘다.
const requestsPerVisit = 4;
const requestsPerCreate = 1;
const averageRequestsPerOperation =
  0.95 * requestsPerVisit + 0.05 * requestsPerCreate;
// 20개 작업(읽기 19, 생성 1)은 HTTP 요청 77개이므로 정수 stage target을 만든다.
const rateTimeUnitSeconds = 77;

const readRate = peak * 0.95 / averageRequestsPerOperation;
const writeRate = peak * 0.05 / averageRequestsPerOperation;

// 설계 1-1 지연 SLO는 방문 합산이 아닌 개별 HTTP 요청의 p95다.
// 성공 응답만 표본으로 삼고 최고 부하 유지 구간에서 판정한다.
const readP95TargetMs = 200;
const writeP95TargetMs = 400;
const stepTargets = {
  redirect_to_confirm: readP95TargetMs,
  confirm_page: readP95TargetMs,
  destination_api: readP95TargetMs,
  click_api: readP95TargetMs,
  create_link: writeP95TargetMs,
};

function scenario(name, target, vus) {
  return {
    executor: 'ramping-arrival-rate',
    exec: name,
    startRate: 0,
    timeUnit: `${rateTimeUnitSeconds}s`,
    preAllocatedVUs: vus,
    gracefulStop: '15s',
    stages: [
      {
        duration: `${rampUp}s`,
        target: Math.round(target * rateTimeUnitSeconds),
      },
      {
        duration: `${steady}s`,
        target: Math.round(target * rateTimeUnitSeconds),
      },
      { duration: `${rampDown}s`, target: 0 },
    ],
  };
}

export const options = {
  setupTimeout: '5m',
  scenarios: {
    reads: scenario('read', readRate, readVUs),
    writes: scenario('write', writeRate, writeVUs),
  },
  systemTags: ['method', 'status', 'name', 'scenario', 'error_code'],
  summaryTrendStats: ['count', 'p(95)', 'p(99)'],
  thresholds: {
    dropped_iterations: ['count==0'],
    ...Object.fromEntries(
      Object.entries(stepTargets).map(([step, target]) => [
        `slo_step_${step}_steady_latency`,
        [`p(95)<=${target}`],
      ])
    ),
  },
};

function metrics(operation, window) {
  const prefix = `slo_${operation}_${window}`;
  return {
    started: new Counter(`${prefix}_started`),
    completed: new Counter(`${prefix}_completed`),
    failed: new Counter(`${prefix}_failed`),
    latency: new Trend(`${prefix}_latency`, true),
  };
}

const series = {
  read: {
    all: metrics('read', 'all'),
    steady: metrics('read', 'steady'),
  },
  write: {
    all: metrics('write', 'all'),
    steady: metrics('write', 'steady'),
  },
};

const httpRequests = {
  all: new Counter('slo_http_requests_all'),
  steady: new Counter('slo_http_requests_steady'),
};

const stepLatency = Object.fromEntries(
  Object.keys(stepTargets).map((step) => [
    step,
    {
      all: new Trend(`slo_step_${step}_all_latency`, true),
      steady: new Trend(`slo_step_${step}_steady_latency`, true),
    },
  ])
);

export function setup() {
  const codes = [];
  const uniqueCodes = new Set();

  // 측정 전 테스트용 링크 생성
  for (let i = 0; i < seedCount; i++) {
    const response = createLink('seed_create_link');
    const code = createdCode(response);

    if (!code || uniqueCodes.has(code)) {
      throw new Error(
        `Seed link ${i + 1}/${seedCount} failed validation (HTTP ${response.status}); earlier requests may have created links`
      );
    }

    codes.push(code);
    uniqueCodes.add(code);
  }

  // 측정 전 실제 확인 페이지 흐름 점검
  // 클릭 API는 호출하지 않아 사전 클릭 통계가 쌓이지 않도록 한다.
  // 목적지 API까지 조회하므로 측정은 모든 코드가 캐시된 상태에서 시작한다.
  for (const code of codes) {
    const redirectResponse = http.get(`${base}/${code}`, {
      redirects: 0,
      timeout: '5s',
      tags: { name: 'preflight_redirect' },
    });

    if (
      redirectResponse.status !== 302
      || redirectResponse.headers.Location !== `/confirm-link?code=${code}`
    ) {
      throw new Error(
        `Preflight redirect failed for ${code}: expected 302 to /confirm-link?code=${code}, got ${redirectResponse.status} ${redirectResponse.headers.Location}`
      );
    }

    const pageResponse = http.get(
      `${base}/confirm-link?code=${code}`,
      {
        redirects: 0,
        timeout: '5s',
        tags: { name: 'preflight_confirm_page' },
      }
    );

    if (
      pageResponse.status !== 200
      || !pageResponse.body.includes('id="go"')
      || !pageResponse.body.includes('id="dest"')
    ) {
      throw new Error(`Preflight confirmation page failed for ${code}`);
    }

    const destinationResponse = http.get(
      `${base}/api/links/${code}/destination`,
      {
        redirects: 0,
        timeout: '5s',
        tags: { name: 'preflight_destination' },
      }
    );

    if (responseUrl(destinationResponse) !== destination) {
      throw new Error(`Preflight destination API failed for ${code}`);
    }
  }

  return { codes };
}

function start(operation) {
  const elapsed = Date.now() - exec.scenario.startTime;
  const active = [series[operation].all];

  if (
    elapsed >= rampUp * 1000
    && elapsed < (rampUp + steady) * 1000
  ) {
    active.push(series[operation].steady);
  }

  for (const metric of active) {
    metric.started.add(1);
  }

  return active;
}

function isSteady(active) {
  return active.includes(series.read.steady)
    || active.includes(series.write.steady);
}

function recordHttpRequest(active) {
  httpRequests.all.add(1);

  if (isSteady(active)) {
    httpRequests.steady.add(1);
  }
}

// 검증을 통과한 응답만 단계별 지연 표본으로 기록한다.
function recordStep(active, step, response) {
  const duration = response.timings.duration;
  stepLatency[step].all.add(duration);

  if (isSteady(active)) {
    stepLatency[step].steady.add(duration);
  }
}

// 중간에 실패한 작업의 경과 시간은 지연 분포를 왜곡하므로 오류 수로만 센다.
function finish(active, success, durationMs) {
  for (const metric of active) {
    metric.completed.add(1);
    metric.failed.add(success ? 0 : 1);

    if (success) {
      metric.latency.add(durationMs);
    }
  }
}

function responseUrl(response) {
  if (response.status !== 200) {
    return null;
  }

  try {
    const body = response.json();
    return typeof body.url === 'string' ? body.url : null;
  } catch (error) {
    return null;
  }
}

export function read(data) {
  const active = start('read');
  const startedAt = Date.now();
  const code = data.codes[Math.floor(Math.random() * data.codes.length)];

  // 1. 단축 코드 진입: 확인 페이지로 302 이동
  recordHttpRequest(active);
  const redirectResponse = http.get(`${base}/${code}`, {
    redirects: 0,
    timeout: '5s',
    tags: { name: 'redirect_to_confirm' },
  });

  if (
    redirectResponse.status !== 302
    || redirectResponse.headers.Location !== `/confirm-link?code=${code}`
  ) {
    finish(active, false, Date.now() - startedAt);
    return;
  }

  recordStep(active, 'redirect_to_confirm', redirectResponse);

  // 2. 확인 페이지 HTML 조회
  recordHttpRequest(active);
  const pageResponse = http.get(
    `${base}/confirm-link?code=${code}`,
    {
      redirects: 0,
      timeout: '5s',
      tags: { name: 'confirm_page' },
    }
  );

  if (
    pageResponse.status !== 200
    || !pageResponse.body.includes('id="go"')
    || !pageResponse.body.includes('id="dest"')
  ) {
    finish(active, false, Date.now() - startedAt);
    return;
  }

  recordStep(active, 'confirm_page', pageResponse);

  // 3. 확인 페이지에서 목적지 URL 조회
  recordHttpRequest(active);
  const destinationResponse = http.get(
    `${base}/api/links/${code}/destination`,
    {
      redirects: 0,
      timeout: '5s',
      tags: { name: 'destination_api' },
    }
  );

  if (responseUrl(destinationResponse) !== destination) {
    finish(active, false, Date.now() - startedAt);
    return;
  }

  recordStep(active, 'destination_api', destinationResponse);

  // 4. 사용자가 이동 버튼을 누른 상황을 POST로 재현
  recordHttpRequest(active);
  const clickResponse = http.post(
    `${base}/api/links/${code}/click`,
    null,
    {
      redirects: 0,
      timeout: '5s',
      tags: { name: 'click_api' },
    }
  );

  const success = responseUrl(clickResponse) === destination;

  if (success) {
    recordStep(active, 'click_api', clickResponse);
  }

  finish(active, success, Date.now() - startedAt);
}

export function write() {
  const active = start('write');

  recordHttpRequest(active);
  const startedAt = Date.now();
  const response = createLink('create_link');
  const success = createdCode(response) !== null;

  if (success) {
    recordStep(active, 'create_link', response);
  }

  finish(active, success, Date.now() - startedAt);
}

function createLink(name) {
  return http.post(
    `${base}/api/links`,
    JSON.stringify({ url: destination }),
    {
      headers: { 'Content-Type': 'application/json' },
      redirects: 0,
      timeout: '5s',
      tags: { name },
    }
  );
}

function createdCode(response) {
  if (response.status !== 201) {
    return null;
  }

  try {
    const body = response.json();

    if (
      typeof body.code === 'string'
      && /^[A-Za-z0-9]{7}$/.test(body.code)
      && typeof body.shortUrl === 'string'
      && body.shortUrl.length > 0
      && body.originalUrl === destination
      && typeof body.expiresAt === 'string'
    ) {
      return body.code;
    }
  } catch (error) {
    return null;
  }

  return null;
}

function count(data, name) {
  return data.metrics[name]?.values.count || 0;
}

function result(data, operation, window, seconds) {
  const prefix = `slo_${operation}_${window}`;
  const started = count(data, `${prefix}_started`);
  const completed = count(data, `${prefix}_completed`);
  const failed = count(data, `${prefix}_failed`);
  const latency = data.metrics[`${prefix}_latency`]?.values;

  return {
    started,
    completed,
    incomplete: started - completed,
    failed,
    error_rate: completed ? failed / completed : null,
    achieved_rps: started / seconds,
    p95_ms: latency?.['p(95)'] ?? null,
    p99_ms: latency?.['p(99)'] ?? null,
  };
}

function stepResults(data, window) {
  return Object.fromEntries(
    Object.entries(stepTargets).map(([step, target]) => {
      const latency = data.metrics[`slo_step_${step}_${window}_latency`]?.values;
      const p95 = latency?.['p(95)'];

      return [step, {
        samples: latency?.count || 0,
        p95_ms: Number.isFinite(p95) ? p95 : null,
        p99_ms: latency?.['p(99)'] ?? null,
        target_p95_ms: target,
        met: Number.isFinite(p95) && p95 <= target,
      }];
    })
  );
}

export function handleSummary(data) {
  const dropped = count(data, 'dropped_iterations');
  const windows = {};

  for (const [window, seconds] of [
    ['all', rampUp + steady + rampDown],
    ['steady', steady],
  ]) {
    const readResult = result(data, 'read', window, seconds);
    const writeResult = result(data, 'write', window, seconds);

    const equivalentSeconds = window === 'all'
      ? rampUp / 2 + steady + rampDown / 2
      : steady;

    readResult.expected_started = readRate * equivalentSeconds;
    writeResult.expected_started = writeRate * equivalentSeconds;

    const total = readResult.started + writeResult.started;
    const measuredHttpRequests = count(
      data,
      window === 'all'
        ? 'slo_http_requests_all'
        : 'slo_http_requests_steady'
    );

    const expectedHttpRequests =
      readResult.started * requestsPerVisit
      + writeResult.started * requestsPerCreate;

    windows[window] = {
      seconds,
      read: readResult,
      write: writeResult,
      read_fraction: total ? readResult.started / total : null,
      write_fraction: total ? writeResult.started / total : null,
      http_requests: measuredHttpRequests,
      http_achieved_rps: measuredHttpRequests / seconds,
      expected_http_requests: expectedHttpRequests,
      steps: stepResults(data, window),
    };
  }

  const valid = dropped === 0
  && Object.values(windows).every((window) =>
    ['read', 'write'].every((operation) =>
      window[operation].started > 0
      && window[operation].started === window[operation].completed
      && Math.abs(
        window[operation].started - window[operation].expected_started
      ) <= 1
    )
  );

  let evaluation = 'invalid';

  if (valid) {
    evaluation = Object.values(windows.steady.steps).every((step) => step.met)
      ? 'pass'
      : 'fail';
  }

  const report = {
    measurement_valid: valid,
    slo_evaluation: evaluation,
    latency_slo: {
      unit: 'single HTTP request p95, successful responses, steady window',
      read_p95_ms: readP95TargetMs,
      write_p95_ms: writeP95TargetMs,
    },
    dropped_iterations: dropped,
    peak_http_rps: peak,
    read_operation_rate: readRate,
    write_operation_rate: writeRate,
    requests_per_visit: requestsPerVisit,
    requests_per_create: requestsPerCreate,
    average_requests_per_operation: averageRequestsPerOperation,
    seed_count: seedCount,
    windows,
  };

  const text = `${JSON.stringify(report, null, 2)}\n`;
  const outputs = { stdout: text };

  if (__ENV.SUMMARY_FILE) {
    outputs[__ENV.SUMMARY_FILE] = text;
  }

  return outputs;
}
