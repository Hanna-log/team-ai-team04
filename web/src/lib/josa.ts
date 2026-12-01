/** 받침에 따라 고르는 조사 짝. 앞이 받침 있을 때 / 없을 때. */
export type JosaPair = '을/를' | '이/가' | '은/는' | '과/와' | '으로/로';

const HANGUL_START = 0xac00;
const HANGUL_END = 0xd7a3;
/** 'ㄹ' 받침 번호(종성 표의 8번). '으로/로'는 ㄹ 받침 뒤에 '로'를 쓴다. */
const RIEUL = 8;

/** 숫자를 한국어로 읽을 때의 받침(0 영, 1 일, 3 삼, 6 육, 7 칠, 8 팔은 받침 있음). 1·7·8은 ㄹ 받침. */
const DIGIT_FINAL: Record<string, number> = { '0': 21, '1': RIEUL, '3': 16, '6': 1, '7': RIEUL, '8': RIEUL };
/** 영문 끝 글자를 읽을 때 받침이 생기는 글자(l 엘, m 엠, n 엔). 나머지는 받침 없음으로 본다. */
const LATIN_FINAL: Record<string, number> = { l: RIEUL, m: 16, n: 4 };

/** 낱말 마지막 소리의 받침 번호(0이면 받침 없음). 괄호·따옴표·공백 같은 기호는 건너뛴다. */
function finalConsonant(word: string): number {
  for (let i = word.length - 1; i >= 0; i--) {
    const ch = word[i];
    const code = ch.charCodeAt(0);
    if (code >= HANGUL_START && code <= HANGUL_END) return (code - HANGUL_START) % 28;
    if (/[0-9]/.test(ch)) return DIGIT_FINAL[ch] ?? 0;
    if (/[a-zA-Z]/.test(ch)) return LATIN_FINAL[ch.toLowerCase()] ?? 0;
  }
  return 0;
}

/** 낱말 뒤에 받침에 맞는 조사만 돌려준다. 예: josa('김예준', '이/가') → '이', josa('고치기', '을/를') → '를'. */
export function josa(word: string, pair: JosaPair): string {
  const [withFinal, withoutFinal] = pair.split('/');
  const final = finalConsonant(word);
  if (pair === '으로/로') return final === 0 || final === RIEUL ? withoutFinal : withFinal;
  return final === 0 ? withoutFinal : withFinal;
}

/** 낱말과 조사를 붙여 돌려준다. 예: withJosa('최하린', '이/가') → '최하린이'. */
export function withJosa(word: string, pair: JosaPair): string {
  return word + josa(word, pair);
}
