import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { NewVersionNotice } from './NewVersionNotice';

const page = (name: string) => new Response(`<script type="module" crossorigin src="/assets/${name}.js"></script>`);

beforeEach(() => sessionStorage.clear());
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('새 버전 알림', () => {
  it('탭으로 돌아왔을 때 새 버전이면 한 번만 새로고침하고, 그래도 예전 화면이면 알림을 보인다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => page('index-new'));
    const reload = vi.fn();
    render(<NewVersionNotice current="/assets/index-old.js" reload={reload} />);
    fireEvent.focus(window);
    await waitFor(() => expect(reload).toHaveBeenCalledTimes(1));
    fireEvent.focus(window);
    expect(await screen.findByText(/새 버전으로 바뀌었어요/)).toBeInTheDocument();
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('쓰던 글이 있으면 새로고침하지 않고 알림만 보인다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => page('index-new'));
    const reload = vi.fn();
    render(<><textarea defaultValue="쓰던 댓글" /><NewVersionNotice current="/assets/index-old.js" reload={reload} /></>);
    fireEvent.focus(window);
    expect(await screen.findByRole('button', { name: '새로고침' })).toBeInTheDocument();
    expect(reload).not.toHaveBeenCalled();
  });

  it('같은 버전이면 아무것도 하지 않는다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => page('index-old'));
    const reload = vi.fn();
    render(<NewVersionNotice current="/assets/index-old.js" reload={reload} />);
    fireEvent.focus(window);
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    expect(reload).not.toHaveBeenCalled();
    expect(screen.queryByRole('status')).toBeNull();
  });
});
