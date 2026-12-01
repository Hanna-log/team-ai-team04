import { describe, expect, it } from 'vitest';
import { josa, withJosa } from './josa';

describe('조사 고르기', () => {
  it('받침이 있으면 을·이·은·과, 없으면 를·가·는·와', () => {
    expect(withJosa('게시글 목록 N+1 고치기', '을/를')).toBe('게시글 목록 N+1 고치기를');
    expect(withJosa('최하린', '이/가')).toBe('최하린이');
    expect(withJosa('이도윤', '이/가')).toBe('이도윤이');
    expect(withJosa('박서연', '은/는')).toBe('박서연은');
    expect(withJosa('서준', '과/와')).toBe('서준과');
    expect(withJosa('김민수', '이/가')).toBe('김민수가');
    expect(withJosa('쿠키 로그인 전환', '을/를')).toBe('쿠키 로그인 전환을');
  });

  it('으로/로는 받침 없음과 ㄹ 받침 뒤에 로', () => {
    expect(josa('서울', '으로/로')).toBe('로');
    expect(josa('부산', '으로/로')).toBe('으로');
    expect(josa('학교', '으로/로')).toBe('로');
  });

  it('영문·숫자로 끝나면 읽는 소리로 고르고 뒤 기호는 건너뛴다', () => {
    expect(withJosa('SecurityConfig.java', '을/를')).toBe('SecurityConfig.java를');
    expect(withJosa('pom.xml', '을/를')).toBe('pom.xml을');
    expect(withJosa('V26', '이/가')).toBe('V26이');
    expect(withJosa('PR #12', '이/가')).toBe('PR #12가');
    expect(withJosa('검색 API (파일·사람·기간)', '을/를')).toBe('검색 API (파일·사람·기간)을');
  });
});
