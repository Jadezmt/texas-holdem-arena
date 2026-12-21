import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

const API_TARGET = 'http://localhost:8080'

// In development the browser talks only to Vite (port 5173), which forwards API calls and
// the WebSocket to the Spring server. The page is therefore same-origin in dev and in
// production (where nginx does the same job), so the client never needs an API base URL.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      '/api': { target: API_TARGET },
      '/ws': { target: API_TARGET, ws: true },
    },
  },
  test: {
    // Pure modules run in Node. Component tests opt into a DOM per file with a
    // `@vitest-environment jsdom` comment.
    environment: 'node',
    include: ['src/**/*.test.{ts,tsx}'],
  },
})
