import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { App } from './App';
import { NewVersionNotice } from './components/NewVersionNotice';
import { ThemeProvider } from './theme';
// 글꼴은 저장소 안에서 내려준다(ADR 0016). Pretendard는 쓰는 글자 묶음만 받는 dynamic subset.
import 'pretendard/dist/web/variable/pretendardvariable-dynamic-subset.css';
import '@fontsource-variable/jetbrains-mono/wght.css';
import './index.css';

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <ThemeProvider>
      <NewVersionNotice />
      <App />
    </ThemeProvider>
  </StrictMode>,
);
