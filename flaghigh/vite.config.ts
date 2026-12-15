import { defineConfig } from 'vite';
import tailwindcss from '@tailwindcss/vite';
import { resolve } from 'node:path';

const WORKER_TARGET = process.env.FLAGHIGH_WORKER_URL || 'http://127.0.0.1:8787';

export default defineConfig({
  root: resolve(__dirname, 'apps/web'),
  publicDir: resolve(__dirname, 'apps/web/public'),
  plugins: [tailwindcss()],
  build: {
    outDir: resolve(__dirname, 'apps/web/dist'),
    emptyOutDir: true,
    target: ['es2022', 'chrome100', 'firefox100', 'safari16'],
    sourcemap: false,
    chunkSizeWarningLimit: 1400,
    rollupOptions: {
      output: {
        manualChunks: {
          maplibre: ['maplibre-gl'],
          topojson: ['topojson-client'],
        },
      },
    },
  },
  server: {
    host: '0.0.0.0',
    port: 5173,
    strictPort: true,
    allowedHosts: true,
    proxy: {
      '/api': { target: WORKER_TARGET, changeOrigin: false },
      '/media': { target: WORKER_TARGET, changeOrigin: false },
    },
  },
  preview: { host: '0.0.0.0', port: 4173, allowedHosts: true },
});
