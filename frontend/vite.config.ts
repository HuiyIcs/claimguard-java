import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
const server = {
  host: '127.0.0.1',
  port: 5173,
  strictPort: true,
  proxy: { '/api': { target: 'http://127.0.0.1:18080', timeout: 300000 } },
}
export default defineConfig({ plugins: [vue()], server, preview: server })
