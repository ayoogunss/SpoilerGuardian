import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    strictPort: true,
    // Windows-mounted WSL workspaces can miss native file change events.
    watch: import.meta.url.startsWith("file:///mnt/c/") ? { usePolling: true, interval: 500 } : undefined,
    proxy: {
      '/ws/discussions': { target: 'ws://127.0.0.1:8080', ws: true },
      '^/api/auth/(register|login|me|refresh|logout)$': 'http://127.0.0.1:8080',
      '^/api/shows(?:/|[?]|$)': 'http://127.0.0.1:8080',
      '^/api/watchlist(?:/|[?]|$)': 'http://127.0.0.1:8080',
      '^/api/progress(?:/|[?]|$)': 'http://127.0.0.1:8080',
      '^/api/spoilers/episodes/': 'http://127.0.0.1:8080',
      '^/api/(discussions|moderation)/': 'http://127.0.0.1:8080',
      '^/api/about$': 'http://127.0.0.1:8080',
      '^/actuator/health$': 'http://127.0.0.1:8080',
    },
  },
})
