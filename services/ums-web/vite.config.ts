/// <reference types="vitest" />
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
    plugins: [react()],
    server: {
        port: 5173,
        proxy: {
            '/api': {
                target: 'http://localhost:8080',
                changeOrigin: true,
            },
            // mock 登录探测后端健康状态用（src/mocks/handlers.ts backendUp）
            '/actuator': {
                target: 'http://localhost:8080',
                changeOrigin: true,
            },
        },
    },
    build: {
        chunkSizeWarningLimit: 1500,
    },
    test: {
        environment: 'jsdom',
        setupFiles: ['./src/tests/setup.ts'],
        globals: true,
        css: false,
    },
});
