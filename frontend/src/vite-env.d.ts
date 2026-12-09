/// <reference types="vite/client" />
/// <reference types="vite-plugin-pwa/client" />

interface ImportMetaEnv {
  readonly VITE_API_MODE?: 'mock' | 'http';
  readonly VITE_API_BASE_URL?: string;
  readonly VITE_MOCK_DELAY_MS?: string;
  readonly VITE_REALTIME_POLL_MS?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
