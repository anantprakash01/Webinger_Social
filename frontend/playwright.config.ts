/**
 * End-to-end tests (CLAUDE.md §13) in the installed Microsoft Edge, so no browser download is needed.
 * `npm run test:e2e` starts its own dev server in mock mode. With E2E_API=http it runs against the
 * Spring Boot API instead (start it first: `cd ../backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=h2`).
 */
import { defineConfig } from '@playwright/test';

const HTTP = process.env.E2E_API === 'http';
const PORT = HTTP ? 5198 : 5199;

export default defineConfig({
  testDir: './e2e',
  timeout: 180_000,
  expect: { timeout: 10_000 },
  fullyParallel: false,
  workers: 1,
  reporter: 'list',
  use: {
    baseURL: `http://localhost:${PORT}`,
    channel: 'msedge',
    viewport: { width: 1280, height: 900 },
    trace: 'retain-on-failure',
  },
  webServer: {
    command: `npx react-router dev --port ${PORT} --strictPort`,
    url: `http://localhost:${PORT}`,
    reuseExistingServer: !process.env.CI,
    timeout: 120_000,
    env: HTTP ? { VITE_API_MODE: 'http' } : { VITE_API_MODE: 'mock', VITE_MOCK_DELAY_MS: '100', VITE_REALTIME_POLL_MS: '3000' },
  },
});
