import { loadEnv, type ProxyOptions } from 'vite';
import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', 'VITE_');
  const apiTarget = env.VITE_API_TARGET || 'http://localhost:8080';
  const sameOriginProxy: ProxyOptions = {
    target: apiTarget,
    changeOrigin: true,
    configure: (proxy) => {
      proxy.on('proxyReq', (proxyReq) => {
        proxyReq.removeHeader('origin');
      });
    },
  };
  const supportsNoWebstorage = Boolean(
    (globalThis as { process?: { allowedNodeEnvironmentFlags?: ReadonlySet<string> } }).process
      ?.allowedNodeEnvironmentFlags?.has('--no-experimental-webstorage'),
  );

  return {
    plugins: [react()],
    server: {
      port: 5173,
      proxy: {
        '/api': sameOriginProxy,
        '/v1': sameOriginProxy,
        '/actuator': sameOriginProxy,
      },
    },
    test: {
      environment: 'jsdom',
      setupFiles: './src/test/setup.ts',
      globals: true,
      poolOptions: supportsNoWebstorage
        ? {
            threads: { execArgv: ['--no-experimental-webstorage'] },
            forks: { execArgv: ['--no-experimental-webstorage'] },
          }
        : undefined,
    },
  };
});
