import { Select, SelectContent, SelectGroup, SelectItem, SelectLabel, SelectTrigger, SelectValue } from '@/components/ui/select';
import { cn } from '@/lib/utils';

export type AppSelectOption = { value: string; label: string; disabled?: boolean; hint?: string };
export type AppSelectGroup = { label: string; options: AppSelectOption[] };

// Base UI Select는 빈 문자열을 '고른 것 없음'과 구분하지 않아, '' 값(전체·기본값 따름 등)은 안에서만 다른 값으로 바꿔 쓴다.
const EMPTY = '__teamai_empty__';
const inner = (v: string) => (v === '' ? EMPTY : v);
const outer = (v: string) => (v === EMPTY ? '' : v);

/**
 * 화면 공용 드롭다운(shadcn/ui Select). native select와 같은 쓰임새로 value·options만 넘기면 된다.
 * - 트리거는 role=combobox 버튼이라 <Label htmlFor={id}>나 aria-label로 이름을 붙인다.
 * - options 대신 groups를 주면 묶음 제목과 함께 보인다.
 */
export function AppSelect({
  id,
  value,
  onValueChange,
  options,
  groups,
  disabled,
  placeholder,
  className,
  size = 'default',
  'aria-label': ariaLabel,
  'aria-describedby': ariaDescribedby,
  name,
}: {
  id?: string;
  value: string;
  onValueChange: (value: string) => void;
  options?: AppSelectOption[];
  groups?: AppSelectGroup[];
  disabled?: boolean;
  placeholder?: string;
  className?: string;
  size?: 'sm' | 'default';
  'aria-label'?: string;
  'aria-describedby'?: string;
  name?: string;
}) {
  const all = groups ? groups.flatMap((g) => g.options) : (options ?? []);
  const items = all.map((o) => ({ value: inner(o.value), label: o.label }));
  const known = all.some((o) => o.value === value);
  const item = (o: AppSelectOption) => (
    <SelectItem key={o.value} value={inner(o.value)} disabled={o.disabled}>
      {o.label}
      {o.hint && <span className="ml-auto pl-3 text-xs text-muted-foreground">{o.hint}</span>}
    </SelectItem>
  );
  return (
    <Select
      items={items}
      value={known ? inner(value) : null}
      onValueChange={(v) => {
        if (typeof v === 'string') onValueChange(outer(v));
      }}
      disabled={disabled}
      name={name}
    >
      <SelectTrigger
        id={id}
        size={size}
        aria-label={ariaLabel}
        aria-describedby={ariaDescribedby}
        className={cn('w-full min-w-0', className)}
      >
        <SelectValue placeholder={placeholder ?? '선택'} />
      </SelectTrigger>
      <SelectContent alignItemWithTrigger={false} align="start" className="min-w-(--anchor-width) w-auto max-w-[min(32rem,calc(100vw-2rem))]">
        {groups
          ? groups.map((g) => (
              <SelectGroup key={g.label}>
                <SelectLabel>{g.label}</SelectLabel>
                {g.options.map(item)}
              </SelectGroup>
            ))
          : all.map(item)}
      </SelectContent>
    </Select>
  );
}
