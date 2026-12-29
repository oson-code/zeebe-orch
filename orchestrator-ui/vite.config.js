import { fileURLToPath, URL } from 'node:url'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

const backend = process.env.BACKEND_URL ?? 'http://localhost:28080'

const at = (path) => fileURLToPath(new URL(path, import.meta.url))
const folders = ['components', 'containers', 'hooks', 'layouts', 'modules', 'providers', 'router', 'services', 'store', 'utils']

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: { alias: { '@': at('./src'), ...Object.fromEntries(folders.map((name) => [`~${name}`, at(`./src/${name}`)])) } },
  server: {
    host: '0.0.0.0',
    port: 23000,
    // the same paths as in nginx.conf, so the session cookie belongs to one origin
    proxy: Object.fromEntries(['/v1', '/oauth2', '/login/oauth2'].map((path) => [path, { target: backend, changeOrigin: false }])),
  },
  build: { chunkSizeWarningLimit: 2500 },
})
