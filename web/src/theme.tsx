import { createContext, useContext, useEffect, useState, type ReactNode } from 'react';
import { Moon, Sun } from 'lucide-react';
import { ToggleGroup, ToggleGroupItem } from '@/components/ui/toggle-group';

export type Theme = 'light' | 'dark';

export const THEME_STORAGE_KEY = 'teamai_theme';

function readStoredTheme(): Theme {
  try {
    return localStorage.getItem(THEME_STORAGE_KEY) === 'dark' ? 'dark' : 'light';
  } catch {
    return 'light';
  }
}

function storeTheme(theme: Theme) {
  try {
    localStorage.setItem(THEME_STORAGE_KEY, theme);
  } catch {
    // 저장할 수 없는 환경(사생활 보호 모드 등)에서는 이번 방문 동안만 적용한다.
  }
}

interface ThemeContextValue {
  theme: Theme;
  setTheme: (theme: Theme) => void;
}

const ThemeContext = createContext<ThemeContextValue>({ theme: 'light', setTheme: () => {} });

export function ThemeProvider({ children }: { children: ReactNode }) {
  const [theme, setThemeState] = useState<Theme>(readStoredTheme);

  useEffect(() => {
    document.documentElement.classList.toggle('dark', theme === 'dark');
  }, [theme]);

  function setTheme(next: Theme) {
    setThemeState(next);
    storeTheme(next);
  }

  return <ThemeContext.Provider value={{ theme, setTheme }}>{children}</ThemeContext.Provider>;
}

export function useTheme() {
  return useContext(ThemeContext);
}

export function ThemeToggle() {
  const { theme, setTheme } = useTheme();
  return (
    <ToggleGroup
      aria-label="화면 밝기"
      variant="outline"
      size="sm"
      spacing={0}
      value={[theme]}
      onValueChange={(values: unknown[]) => {
        const next = values[0];
        if (next === 'light' || next === 'dark') setTheme(next);
      }}
    >
      <ToggleGroupItem value="light" aria-label="밝은 화면">
        <Sun aria-hidden="true" />
        밝게
      </ToggleGroupItem>
      <ToggleGroupItem value="dark" aria-label="어두운 화면">
        <Moon aria-hidden="true" />
        어둡게
      </ToggleGroupItem>
    </ToggleGroup>
  );
}
