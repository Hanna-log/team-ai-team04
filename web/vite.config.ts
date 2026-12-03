import { loadEnv, type ProxyOptions } from 'vite';
import { defineConfig } from 'vitest/config';
import path from 'node:path';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', 'VITE_');
  const ogOrigin = (env.VITE_OG_ORIGIN || process.env.VITE_OG_ORIGIN || '').replace(/\/+$/, '');
  const apiTarget = env.VITE_API_TARGET || 'http://localhost:8080';
  const sameOriginProxy: ProxyOptions = {
    target: apiTarget,
    changeOrigin: true,
    configure: (proxy) => {
      // 서버는 쿠키로 들어온 쓰기 요청의 Origin을 확인한다(CSRF 막기, ADR 0013).
      // 개발 서버 자기 주소에서 온 요청만 서버 주소 Origin으로 바꿔 넘기고, 다른 주소에서 온 Origin은 그대로 둬서 서버가 막게 한다.
      proxy.on('proxyReq', (proxyReq, req) => {
        const origin = req.headers.origin;
        if (!origin) return;
        let originHost = '';
        try {
          originHost = new URL(origin).host;
        } catch {
          return;
        }
        if (originHost === req.headers.host) {
          proxyReq.setHeader('origin', new URL(apiTarget).origin);
        }
      });
    },
  };
  const supportsNoWebstorage = Boolean(
    (globalThis as { process?: { allowedNodeEnvironmentFlags?: ReadonlySet<string> } }).process
      ?.allowedNodeEnvironmentFlags?.has('--no-experimental-webstorage'),
  );

  return {
    plugins: [
      react(),
      tailwindcss(),
      {
        name: 'inject-og-origin',
        transformIndexHtml(html) {
          return html.replaceAll('%VITE_OG_ORIGIN%', ogOrigin);
        },
      },
    ],
    resolve: {
      alias: { '@': path.resolve(__dirname, './src') },
    },
    server: {
      port: 5173,
      // 도움말은 저장소의 docs/guide와 캡처를 빌드할 때 넣는다(ADR 0015).
      fs: { allow: ['.', '../docs/guide', '../docs/design/screenshots'] },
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
