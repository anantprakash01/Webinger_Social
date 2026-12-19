#!/usr/bin/env node
/**
 * Checks a deployed UAT site from the outside. Run after every deploy (Node 18+, no other dependencies):
 *   node deploy/uat/smoke.mjs https://uat.example.com tester:site-password
 * Exits 1 if anything fails. For a local try (UAT_DOMAIN=localhost), Caddy's local certificate is accepted.
 */
const [base0, auth] = process.argv.slice(2);
if (!base0 || !auth) {
  console.error('Usage: node smoke.mjs https://uat.example.com user:site-password');
  process.exit(2);
}
const base = base0.replace(/\/+$/, '');
if (new URL(base).hostname === 'localhost') process.env.NODE_TLS_REJECT_UNAUTHORIZED = '0';
const basic = { Authorization: `Basic ${Buffer.from(auth).toString('base64')}` };

let failed = 0;
async function check(name, fn) {
  try {
    const detail = await fn();
    console.log(`OK    ${name}${detail ? ` (${detail})` : ''}`);
  } catch (e) {
    failed++;
    console.log(`FAIL  ${name}: ${e.message}`);
  }
}
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg);
};
const get = (path, headers = {}) => fetch(base + path, { headers, redirect: 'manual' });

await check('pages need the site password', async () => {
  expect((await get('/')).status === 401, 'expected 401 without the password');
  const r = await get('/', basic);
  expect(r.status === 200, `status ${r.status} with the password`);
  return 'home 200 with it';
});

await check('kept out of search engines', async () => {
  const r = await get('/pricing', basic);
  expect(/noindex/.test(r.headers.get('x-robots-tag') ?? ''), `X-Robots-Tag is "${r.headers.get('x-robots-tag')}"`);
  const robots = await (await get('/robots.txt', basic)).text();
  expect(/Disallow: \/\s*$/m.test(robots) && !/Sitemap:/.test(robots), `robots.txt is:\n${robots}`);
});

await check('API is healthy and served over HTTPS', async () => {
  const r = await get('/api/v1/actuator/health');
  const body = await r.json();
  expect(r.status === 200 && body.status === 'UP', `health ${r.status} ${JSON.stringify(body)}`);
  return 'UP';
});

await check('metrics are not public', async () => {
  const r = await get('/api/v1/actuator/prometheus');
  expect(r.status === 404, `status ${r.status}`);
});

await check('demo sign-in works and the refresh cookie is Secure', async () => {
  const r = await fetch(`${base}/api/v1/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email: 'brand@demo.test', password: 'demo1234' }),
  });
  expect(r.status === 200, `login status ${r.status}`);
  const cookie = r.headers.get('set-cookie') ?? '';
  expect(/;\s*Secure/i.test(cookie) && /HttpOnly/i.test(cookie), `cookie is "${cookie}"`);
  const token = (await r.json()).accessToken;
  const me = await fetch(`${base}/api/v1/me`, { headers: { Authorization: `Bearer ${token}` } });
  expect(me.status === 200, `GET /me ${me.status}`);
  return 'brand@demo.test';
});

await check('public pages are rendered on the server with this address', async () => {
  const html = await (await get('/u/leomakes', basic)).text();
  expect(/<h1[^>]*>[^<]*Leo Fernandes/.test(html), 'profile heading missing from the HTML');
  expect(html.includes(`<link rel="canonical" href="${base}/u/leomakes"`), 'canonical link does not use this address (PUBLIC_SITE_URL)');
  const cat = await get('/influencers/instagram', basic);
  expect(cat.status === 200, `category page ${cat.status}`);
});

await check('Mailpit inbox is behind the site password', async () => {
  expect((await get('/mailpit/')).status === 401, 'expected 401 without the password');
  expect((await get('/mailpit/', basic)).status === 200, 'inbox not reachable with the password');
});

await check('WebSocket endpoint is routed to the API', async () => {
  // A plain GET (no upgrade) reaches Spring, which refuses it; 404 would mean the route is missing.
  const r = await get('/ws');
  expect(r.status !== 404 && r.status !== 401 && r.status < 500, `status ${r.status}`);
  return `GET without upgrade: ${r.status}`;
});

console.log(failed ? `\n${failed} check(s) failed.` : '\nAll checks passed.');
process.exit(failed ? 1 : 0);
