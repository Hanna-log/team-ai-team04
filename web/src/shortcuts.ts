import { useCallback, useState } from 'react';

/** 한 글자 단축키(`C` 새 카드) 켜기/끄기를 이 브라우저에 기억하는 자리. 값이 'off'일 때만 꺼진다(기본 켜짐). */
export const SINGLE_KEY_STORAGE_KEY = 'teamai_single_key_shortcuts';

function readEnabled(): boolean {
  try {
    return localStorage.getItem(SINGLE_KEY_STORAGE_KEY) !== 'off';
  } catch {
    return true;
  }
}

/**
 * 한 글자 단축키 켜기/끄기(WCAG 2.1.4). 음성 입력·받아쓰기 사용자가 끌 수 있게 한다.
 * 저장할 수 없는 환경(사생활 보호 모드 등)에서는 이번 방문 동안만 적용한다.
 */
export function useSingleKeyShortcuts(): [boolean, (enabled: boolean) => void] {
  const [enabled, setEnabledState] = useState<boolean>(readEnabled);
  const setEnabled = useCallback((next: boolean) => {
    setEnabledState(next);
    try {
      if (next) localStorage.removeItem(SINGLE_KEY_STORAGE_KEY);
      else localStorage.setItem(SINGLE_KEY_STORAGE_KEY, 'off');
    } catch {
      // 저장 못 하면 이번 방문 동안만.
    }
  }, []);
  return [enabled, setEnabled];
}
