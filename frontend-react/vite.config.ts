/// <reference types="vitest/config" />
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vite';

// The dev server proxies /api to the backend, like the Angular one (frontend/proxy.conf.json): the SPA and the API
// share one origin, so the session cookie and XSRF work without CORS (ADR-0009). 5173 leaves 4200 to Angular, so
// both frontends can run side by side against the same backend (ADR-0015). LEADLENS_BACKEND points the proxy at
// another backend, e.g. one started with the fake LLM for the e2e suite.
const backend = {
  target: process.env.LEADLENS_BACKEND ?? 'http://localhost:8080',
  changeOrigin: true,
  secure: false,
};

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  server: {
    port: Number(process.env.PORT ?? 5173),
    strictPort: true,
    proxy: { '/api': backend, '/actuator': backend },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test-setup.ts'],
    include: ['src/**/*.test.{ts,tsx}'],
    css: false,
  },
});
