import { describe, expect, test } from 'vitest'

import { stable } from './stable.ts'

/** What the code gives, as it was and as it is written for a wiki. */
const both = (code: string): unknown[] =>
  [code, stable(code)].map(one => (0, eval)(`(${one})`) as unknown)

const accent = '\u0301'
const kelvin = '\u212a'
const qa = '\u0958'

describe('code written so that a wiki saves it as it is', () => {
  test('has the characters that would change by their numbers, and the others as they are', () => {
    const written = stable(`["Замок", "a${accent}", "${kelvin}${qa}", "\u1100\u1161", "\u0007"]`)
    expect(written).toBe(
      '["Замок", "a\\u0301", "\\u212a\\u0958", "\u1100\\u1161", "\\u0007"]'
    )
    expect(written.normalize('NFC')).toBe(written)
  })

  test('means the same in strings and templates', () => {
    for (const code of [`"a${accent}\\\\${accent}"`, `'${qa}'`, `\`${kelvin}\${1}${accent}\``]) {
      const [before, after] = both(code)
      expect(after).toBe(before)
    }
  })

  // The range runs backwards once the wiki has taken the sign apart.
  test('means the same in expressions, for characters beyond the first plane too', () => {
    const bold = '\u{1d15e}'
    for (const code of [`/[\u0904-${qa}]/`, `/^[${bold}]$/u`, `/^${bold}$/`, `/[${accent}]/`]) {
      const [before, after] = both(code) as RegExp[]
      for (const text of [qa, bold, accent, 'a', '\u0905', '\ud834', 'u']) {
        expect(after!.test(text)).toBe(before!.test(text))
      }
    }
  })

  test('is refused where the number would not mean the character', () => {
    expect(() => stable(`String.raw\`${accent}\``)).toThrow(/tagged/)
    expect(() => stable(`"\\${accent}"`)).toThrow(/backslash/)
    expect(stable('String.raw`Замок`')).toBe('String.raw`Замок`')
  })
})
