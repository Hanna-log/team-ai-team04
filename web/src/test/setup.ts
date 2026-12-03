import '@testing-library/jest-dom/vitest';
import { configure } from '@testing-library/react';
import { afterEach } from 'vitest';

// 오늘 밖의 화면은 React.lazy로 나눠 받는다(ui/02). 여러 시험 파일이 함께 돌면 첫 import가 1초를 넘길 수 있어
// findBy·waitFor 기본 대기(1초)를 늘린다. 화면이 실제로 안 열리면 여전히 실패한다.
configure({ asyncUtilTimeout: 4000 });

afterEach(() => {
  if (typeof window !== 'undefined') {
    window.history.replaceState(null, '', '/');
  }
});
