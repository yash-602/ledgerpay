import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

const backend = 'http://localhost:8080'

// In development the Vite dev server proxies API calls to Spring Boot.
// "npm run build" writes the production bundle into Spring Boot's static folder,
// so the backend serves the UI and the API from one origin (no CORS needed).
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': backend,
      '/demo': backend,
      '/swagger-ui': backend,
      '/v3/api-docs': backend,
      '/actuator': backend,
    },
  },
  build: {
    outDir: '../src/main/resources/static',
    emptyOutDir: true,
  },
})
