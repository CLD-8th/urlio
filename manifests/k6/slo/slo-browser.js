import { check } from 'k6';
import { browser } from 'k6/browser';
import exec from 'k6/execution';
import http from 'k6/http';
import { Trend } from 'k6/metrics';
import { baseUrl, destinationUrl, required } from './slo-config.js';

const base = baseUrl();
const flow = required('FLOW');
if (!['guest', 'auth'].includes(flow)) throw new Error('FLOW must be guest or auth');
const destination = flow === 'guest' ? destinationUrl() : null;
const loginId = flow === 'auth' ? required('LOGIN_ID') : null;
const password = flow === 'auth' ? required('PASSWORD') : null;
if (flow === 'auth' && (!/^[A-Za-z0-9]{4,20}$/.test(loginId) || password.length < 8)) {
  throw new Error('LOGIN_ID must be 4-20 alphanumeric characters and PASSWORD at least 8 characters');
}

const uiDuration = {
  create: new Trend('ui_create_link_duration', true),
  visit: new Trend('ui_visit_link_duration', true),
  signup: new Trend('ui_signup_duration', true),
  login: new Trend('ui_login_duration', true),
};

export const options = {
  scenarios: {
    browser: {
      executor: 'shared-iterations',
      vus: 1,
      iterations: 1,
      maxDuration: '2m',
      options: { browser: { type: 'chromium' } },
    },
  },
  thresholds: { checks: ['rate==1'] },
  summaryTrendStats: ['avg', 'min', 'max'],
};

export default async function () {
  const page = await browser.newPage();
  try {
    if (flow === 'guest') {
      await guest(page);
    } else {
      await auth(page);
    }
  } catch (error) {
    exec.test.fail(`Browser flow failed: ${errorMessage(error)}`);
    throw error;
  } finally {
    await page.close();
  }
}

async function guest(page) {
  await page.goto(`${base}/`);
  await page.locator('#url-input').fill(destination);

  const started = Date.now();
  await page.locator('#shorten-button').click();
  await page.locator('#result').waitFor({ state: 'visible', timeout: 10000 });
  uiDuration.create.add(Date.now() - started);

  const shortUrl = await page.locator('#short-url').getAttribute('href');
  if (typeof shortUrl !== 'string') {
    throw new Error('Created short URL is missing');
  }
  const hasExpectedOrigin = shortUrl.startsWith(`${base}/`);
  const shortUrlPath = hasExpectedOrigin ? shortUrl.slice(base.length) : '';
  const codeMatch = shortUrlPath.match(/^\/([A-Za-z0-9]{7})$/);
  const isExpectedOrigin = hasExpectedOrigin && Boolean(codeMatch);


  if (!check(isExpectedOrigin, {
    'created URL uses the configured origin and a valid code': (ok) => ok,
  })) {
    throw new Error('Created short URL does not use BASE_URL or has an invalid code');
  }

  const code = codeMatch[1];
  const expectedConfirmUrl = `${base}/confirm-link?code=${code}`;

  const response = http.get(shortUrl, { redirects: 0, timeout: '5s' });

  if (!check(response, {
    'created URL redirects to the confirmation page': (r) =>
      r.status === 302 && r.headers.Location === `/confirm-link?code=${code}`,
  })) {
    throw new Error('Created short URL did not redirect to the confirmation page');
  }

  const navigationStarted = Date.now();
  await page.goto(shortUrl, { waitUntil: 'domcontentloaded' });

  await page.locator('#go').waitFor({ state: 'visible', timeout: 10000 });
  await page.locator('#dest').waitFor({ state: 'attached', timeout: 10000 });

  if (!check(page.url(), {
    'short URL opens the confirmation page': (url) => url === expectedConfirmUrl,
  })) {
    throw new Error('Browser did not reach the confirmation page');
  }

  const expectedBrowserUrl = await page.evaluate(
    (url) => new URL(url).href,
    destination
  );

  await Promise.all([
    page.waitForURL(expectedBrowserUrl, { timeout: 15000 }),
    page.locator('#go').click(),
  ]);

  uiDuration.visit.add(Date.now() - navigationStarted);

  if (!check(page.url(), {
    'browser reaches the approved destination after confirmation': (url) =>
      url === expectedBrowserUrl,
  })) {
    throw new Error('Browser did not reach DESTINATION_URL after confirmation');
  }
}

async function auth(page) {
  await page.goto(`${base}/signup`);
  await page.locator('#login-id').fill(loginId);
  await page.locator('#password').fill(password);
  await page.locator('#password-confirm').fill(password);
  const signupStarted = Date.now();
  await submitAuthForm(page, `${base}/login?joined=1`, 'Signup');
  uiDuration.signup.add(Date.now() - signupStarted);
  await page.locator('#notice').waitFor({ state: 'visible' });

  await page.locator('#login-id').fill(loginId);
  await page.locator('#password').fill(password);
  const loginStarted = Date.now();
  await submitAuthForm(page, `${base}/`, 'Login');
  await page.locator('#logout-button').waitFor({ state: 'visible' });
  uiDuration.login.add(Date.now() - loginStarted);
  check(await page.locator('#logout-button').isVisible(), {
    'login displays the authenticated header': (visible) => visible,
  });
}

async function submitAuthForm(page, expectedUrl, action) {
  try {
    await Promise.all([
      page.waitForURL(expectedUrl),
      page.locator('#submit-button').click(),
    ]);
  } catch (error) {
    let formError = '';
    try {
      formError = await page.evaluate(() =>
        document.querySelector('#form-error')?.textContent?.trim() || '');
    } catch (inspectionError) {
      console.warn(`Could not read ${action.toLowerCase()} form error: ${errorMessage(inspectionError)}`);
    }
    const detail = formError ? `; form error: ${formError}` : '';
    throw new Error(`${action} failed: ${errorMessage(error)}; current URL: ${page.url()}${detail}`);
  }
}

function errorMessage(error) {
  return typeof error?.message === 'string' ? error.message : String(error);
}
