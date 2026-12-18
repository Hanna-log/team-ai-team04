import { describe, expect, it } from 'vitest';
import { formatActivityTime, isDayOnly } from './format';

describe('활동 시각', () => {
  it('서버가 날짜로 묶은 값(한국 시간 자정)은 날짜만, 본인 시각은 시각까지 보여 준다', () => {
    expect(isDayOnly('2026-12-09T15:00:00Z')).toBe(true);
    expect(formatActivityTime('2026-12-09T15:00:00Z')).toMatch(/12\. 10\.?$/);
    expect(isDayOnly('2026-12-10T06:07:00Z')).toBe(false);
    expect(formatActivityTime('2026-12-10T06:07:00Z')).toMatch(/\d{2}:07$/);
    expect(formatActivityTime(null)).toBe('-');
  });
});
