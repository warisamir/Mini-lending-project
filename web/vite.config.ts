import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

/** The public demo must not look like an offer in a search result or a shared link either. */
const demoLabel = {
  name: 'demo-label',
  transformIndexHtml: (html: string) => html
    .replace(/<title>.*<\/title>/, '<title>Demo: B2B Lending</title><meta name="robots" content="noindex" />')
    .replace(/(name="description" content=")[^"]*/, '$1A demo with made-up data. Not a real lender, and no loans are offered.'),
}

export default defineConfig(({ mode }) => ({
  plugins: [react(), mode === 'preview' && demoLabel],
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
}))
