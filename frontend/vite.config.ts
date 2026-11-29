import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// base: './' → 빌드 결과가 상대 경로로 파일을 불러온다.
// 실제 경로(/ci 등)는 서버가 index.html 의 <base href> 를 바꿔서 정한다 (SpaWebConfig).
export default defineConfig({
  base: './',
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://localhost:8080',
      '/actuator': 'http://localhost:8080',
    },
  },
})
