// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import react from '@vitejs/plugin-react'
import { loadEnv, type ProxyOptions } from 'vite'
import { defineConfig } from 'vitest/config'

// `npm run dev` (in apps/helper) serves the helper's pages at /helper/ and sends the API to the stack named by
// HEALDAN_DEV_TARGET, a running Healdan (http://127.0.0.1:8080 unless set), as the other apps' dev servers do: the
// web-session route refuses a request whose Origin isn't the server's own, so the proxy rewrites it.
export default defineConfig(({ mode }) => {
  const target = loadEnv(mode, '.', 'HEALDAN_').HEALDAN_DEV_TARGET || 'http://127.0.0.1:8080'
  const toStack: ProxyOptions = { target, changeOrigin: true, headers: { Origin: target } }
  return {
    base: '/helper/',
    // pressable.css, which every app's page links, is @healdan/ui's
    publicDir: '../../packages/ui/public',
    plugins: [react()],
    server: {
      proxy: { '/api': toStack },
    },
    build: {
      outDir: 'dist',
      sourcemap: false,
      // As the other apps': React Aria is a chunk of its own
      chunkSizeWarningLimit: 600,
      // The libraries are chunks of their own, as in the other apps. The helper's web view keeps no cache from one window
      // to the next (its store isn't persistent), so each window loads them again. No PDF.js.
      rolldownOptions: {
        output: {
          codeSplitting: {
            groups: [
              { name: 'react-aria', test: /node_modules[\\/](react-aria|react-aria-components|react-stately|@react-aria|@react-stately|@react-types|@internationalized)[\\/]/ },
              { name: 'vendor', test: /node_modules[\\/]/ },
            ],
          },
        },
      },
    },
    test: {
      environment: 'jsdom',
      include: ['src/**/*.test.{ts,tsx}'],
      globals: false,
      setupFiles: ['src/test/setup.ts'],
      css: { include: [/\.css/], modules: { classNameStrategy: 'non-scoped' } },
    },
  }
})
