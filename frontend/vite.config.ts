import { fileURLToPath, URL } from 'node:url';
import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';
import { reactRouter } from '@react-router/dev/vite';
import { VitePWA } from 'vite-plugin-pwa';

// Vitest renders components directly (no server rendering), so it uses the plain React plugin.
const vitest = !!process.env.VITEST;

export default defineConfig({
  plugins: [
    vitest ? react() : reactRouter(),
    VitePWA({
      // Registered from src/root.tsx; there is no index.html to inject a script into.
      injectRegister: false,
      registerType: 'autoUpdate',
      workbox: {
        // Pages are rendered by the server, so there is no app-shell index.html to fall back to.
        navigateFallback: null,
        globPatterns: ['**/*.{js,css,svg,png,webp,woff2}'],
      },
      includeAssets: ['icon.svg'],
      manifest: {
        name: 'Webinger Collab — Creator Marketplace',
        short_name: 'Webinger Collab',
        description: 'Book and pay social media creators, with payment held in escrow until you approve the work.',
        theme_color: '#D40000',
        background_color: '#FFFFFF',
        display: 'standalone',
        start_url: '/',
        icons: [{ src: 'icon.svg', sizes: 'any', type: 'image/svg+xml', purpose: 'any maskable' }],
      },
    }),
  ],
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  // Scan every source file for packages when the dev server starts. Otherwise lazily loaded screens reveal new
  // packages after the first page has loaded, and Vite reloads the page mid-session ("new dependencies
  // optimized"), which broke the E2E journey on a fresh install (CI).
  optimizeDeps: {
    entries: ['src/**/*.{ts,tsx}', '!src/**/*.test.{ts,tsx}', '!src/test/**'],
  },
  server: {
    port: 5173,
    // Phase 1: forward API calls to Spring Boot running on 8080
    proxy: { '/api': 'http://localhost:8080', '/ws': { target: 'ws://localhost:8080', ws: true, rewrite: (p) => `/api/v1${p}` } },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    // Playwright specs in e2e/ run with `npm run test:e2e`, not Vitest.
    include: ['src/**/*.test.{ts,tsx}'],
    css: false,
    // Page-level tests type, wait for debounces and render whole pages; 5 s is too tight for them.
    testTimeout: 20_000,
    // Page-level jsdom tests are CPU-heavy; running every file at once starved them and made them flaky.
    maxWorkers: 4,
    env: { VITE_API_MODE: 'mock', VITE_MOCK_DELAY_MS: '0', VITE_REALTIME_POLL_MS: '500' },
  },
});
