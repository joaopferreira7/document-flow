import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig(({ mode }) => ({
  // na versão publicada a página de apresentação fica na raiz e as telas, em /app
  ...(mode === 'demo' && { base: '/app/', build: { outDir: 'dist/app' } }),
  plugins: [react()],
  server: {
    port: 5173,
    // o navegador só fala com esta origem: o cookie da sessão funciona e a API não precisa de CORS
    proxy: { '/api': 'http://localhost:8080' },
  },
  test: {
    environment: 'jsdom',
    restoreMocks: true,
    unstubGlobals: true,
    // o .env.local de quem roda não pode mudar o resultado
    env: { VITE_DEMO_EMAIL: '', VITE_DEMO_PASSWORD: '', VITE_RECORDED: '' },
  },
}))
