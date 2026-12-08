import { fireEvent, screen, within } from '@testing-library/react';

/**
 * shadcn/ui Select(AppSelect)에서 항목 고르기. 트리거(role=combobox)를 열고 이름이 같은 항목(role=option)을 누른다.
 * native select의 fireEvent.change 대신 쓴다.
 */
export async function chooseOption(trigger: HTMLElement, optionName: string | RegExp) {
  fireEvent.click(trigger);
  const listbox = await screen.findByRole('listbox');
  const option = within(listbox).getByRole('option', { name: optionName });
  // Base UI는 jsdom에서 click만으로는 고르지 않아, 실제 마우스처럼 누름·뗌·클릭을 차례로 보낸다.
  fireEvent.pointerDown(option);
  fireEvent.mouseDown(option);
  fireEvent.pointerUp(option);
  fireEvent.mouseUp(option);
  fireEvent.click(option);
}

/** 열린 목록의 항목 이름들(열고, 읽고, 닫는다). */
export async function optionNames(trigger: HTMLElement): Promise<string[]> {
  fireEvent.click(trigger);
  const listbox = await screen.findByRole('listbox');
  const names = within(listbox).getAllByRole('option').map((o) => o.textContent?.trim() ?? '');
  fireEvent.keyDown(listbox, { key: 'Escape' });
  return names;
}

/** 트리거에 보이는 고른 값 글자(아이콘 빼고). */
export function selectedText(trigger: HTMLElement): string {
  return trigger.querySelector('[data-slot="select-value"]')?.textContent?.trim() ?? '';
}

/** 목록을 열어 그 항목이 막혀 있는지(고를 수 없는지) 본다. */
export async function optionDisabled(trigger: HTMLElement, optionName: string | RegExp): Promise<boolean> {
  fireEvent.click(trigger);
  const listbox = await screen.findByRole('listbox');
  const option = within(listbox).getByRole('option', { name: optionName });
  const disabled = option.getAttribute('aria-disabled') === 'true' || option.hasAttribute('data-disabled');
  fireEvent.keyDown(listbox, { key: 'Escape' });
  return disabled;
}
