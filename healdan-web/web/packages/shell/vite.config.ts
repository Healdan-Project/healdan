// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// The package's own tests. What it draws is tested in each app, inside that app's frame, but for the access components,
// which both apps share and draw differently (src/access/), and the frame's top bar and layout (src/frame/TopBar.test.tsx),
// whose look every app shares; the narrow window's behaviour is still tested in each app's frame.
export default defineConfig({
  plugins: [react()],
  test: {
    environment: 'jsdom',
    include: ['src/**/*.test.{ts,tsx}'],
    globals: false,
    setupFiles: ['src/test/setup.ts'],
    css: { include: [/\.css/], modules: { classNameStrategy: 'non-scoped' } },
  },
})
