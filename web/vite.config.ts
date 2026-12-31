import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [react()],
  server: {
    port: 3000,
    strictPort: true,
    proxy: {
      '/api/v1/payments': 'http://localhost:8081',
      '/api': 'http://localhost:8082',
    },
  },
  // The 3D library is one large file that is loaded only by pages that draw.
  build: { chunkSizeWarningLimit: 900 },
  test: { environment: 'jsdom', globals: true, setupFiles: './src/test-setup.ts' },
})
