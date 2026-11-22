import { fileURLToPath, URL } from 'node:url';
import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';
import { VitePWA } from 'vite-plugin-pwa';

export default defineConfig({
  plugins: [
    react(),
    VitePWA({
      injectRegister: 'script-defer',
      registerType: 'autoUpdate',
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
