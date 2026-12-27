// The files as they are built: what a wiki takes, and what must not be in them.
import { execFileSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

import { parse } from 'acorn'
import { afterAll, beforeAll, describe, expect, test } from 'vitest'

import { beyond, beyondInStyle, newer } from './floor.ts'

const out = mkdtempSync(join(tmpdir(), 'monument-lists-'))
let loader = ''
let editor = ''
let style = ''

beforeAll(() => {
  // In a process of its own: a test's environment would be built into the files.
  const { NODE_ENV: _, ...env } = process.env
  for (const mode of ['loader', 'editor']) {
    execFileSync(
      process.execPath,
      ['node_modules/vite/bin/vite.js', 'build', '-c', 'vite.gadget.config.ts', '--mode', mode]
        .concat('--outDir', out, '--logLevel', 'error'),
      { env, stdio: ['ignore', 'ignore', 'inherit'] }
    )
  }
  const read = (name: string): string => readFileSync(join(out, name), 'utf8')
  loader = read('loader.js')
  editor = read('monument-lists.js')
  style = read('monument-lists.css')
}, 60_000)
afterAll(() => rmSync(out, { recursive: true }))

const both = () => [loader, editor]
const size = (text: string): number => new Blob([text]).size

describe('the built files', () => {
  test('are small: the loader is read on every page', () => {
    expect(size(loader)).toBeLessThan(8 * 1024)
    expect(size(editor)).toBeLessThan(500 * 1024)
  })

  test('are of the edition that ResourceLoader takes', () => {
    for (const code of both()) {
      expect(() => parse(code, { ecmaVersion: 2019, sourceType: 'script' })).not.toThrow()
    }
    // The parser does refuse what is newer.
    expect(() => parse('a?.b', { ecmaVersion: 2019 })).toThrow()
  })

  // Raising it leaves people behind: see DECISIONS.md, "Browsers", and the loader's own test.
  test('ask for no newer browser than is said', () => {
    // Each of these two is used only where it is there.
    expect(beyond(editor, newer.editor)).toEqual(['Segmenter', 'requestIdleCallback'])
    expect(beyond(loader, newer.loader)).toEqual([])
    expect(beyondInStyle(style)).toEqual([])
  })

  test('have neither Vue nor Codex, which are the wiki\u2019s', () => {
    expect(editor).toMatch(/require\(["'`]vue["'`]\)/)
    expect(editor).toMatch(/require\(["'`]@wikimedia\/codex["'`]\)/)
    for (const own of ['__v_isRef', '__v_isVNode', 'cdx-text-input__input']) {
      for (const code of both()) expect(code).not.toContain(own)
    }
  })

  test('make no code of a text', () => {
    for (const code of both()) expect(code).not.toMatch(/\beval\s*\(|\bnew Function\b|\bFunction\s*\(/)
  })

  test('are read by the wiki as code alone: no signature, link or template in them is taken', () => {
    for (const code of [...both(), style]) {
      expect(code).toMatch(/^\/\*[^]*?<nowiki>/)
      expect(code.trimEnd()).toMatch(/<\/nowiki> \*\/$/)
      // Only the last ends it.
      expect(code.match(/<\/nowiki\s*>/gi)).toHaveLength(1)
      expect(code).not.toMatch(/<\/script/i)
    }
  })

  // MediaWiki turns what is saved into NFC and replaces what no text may hold.
  test('are the same once a wiki has saved them', () => {
    for (const code of [...both(), style]) {
      expect(code.normalize('NFC') === code).toBe(true)
      expect(code).not.toMatch(/[\0-\x08\x0b-\x1f\x7f\ufffd-\uffff]|\p{Cs}/u)
      // One would join a character that the wiki's own tables compose and ours do not.
      expect(code).not.toMatch(/\p{M}/u)
    }
  })

  test('say whose they are, and the licences of what they hold', () => {
    for (const code of [...both(), style]) {
      const head = code.slice(0, code.indexOf('*/'))
      expect(head).toContain('https://github.com/UkrainianWiki/mediawiki4s')
      expect(head).toContain('GPL-3.0-or-later')
    }
    const head = editor.slice(0, editor.indexOf('*/'))
    expect(head).toContain('banana-i18n 2.4.1')
    expect(head).toContain('@wikimedia/codex-icons 2.9.0')
    expect(head).toMatch(/Permission is hereby granted/)
    expect(head).not.toMatch(/\nvue |@wikimedia\/codex 2/)
  })

  test('hold what the editor needs of the wiki\u2019s modules', () => {
    expect(editor).toContain('createElementBlock')
    expect(editor).toMatch(/CdxDialog["'`]?:\s*\[[^\]]*primaryAction/)
    expect(editor).toMatch(/CdxTextInput["'`]?:\s*\[/)
    expect(both().join()).not.toMatch(/__[A-Z]+__/)
  })

  test('have the names of the templates and the texts of the button', () => {
    for (const text of ['ВЛП-рядок', 'Tabelrij rijksmonument', 'Редагувати список']) {
      expect(loader).toContain(text)
    }
  })
})

describe('the style', () => {
  /** The selectors of the rules, at any depth. */
  const selectors = (): string[] => {
    const sheet = new CSSStyleSheet()
    sheet.replaceSync(style)
    const of = (rules: CSSRuleList): string[] =>
      [...rules].flatMap(rule =>
        rule instanceof CSSStyleRule
          ? [rule.selectorText]
          : 'cssRules' in rule
            ? of(rule.cssRules as CSSRuleList)
            : []
      )
    return of(sheet.cssRules)
  }

  test('touches nothing of the page but what is ours', () => {
    expect(selectors().length).toBeGreaterThan(100)
    const foreign = selectors().flatMap(one => one.split(/,(?![^(]*\))/)).filter(one => !/\.ml-/.test(one))
    expect(foreign).toEqual([])
  })

  // Only some skins bring the tokens: elsewhere the value beside each is what is seen.
  test('has the light value beside every token, as Codex has', () => {
    const root = readFileSync(
      'node_modules/@wikimedia/codex-design-tokens/theme-wikimedia-ui-root.css',
      'utf8'
    )
    // The build writes a colour in its shortest form.
    const short = (value: string): string =>
      value.replace(/^rgba\( 0, 0, 0, ([\d.]+) \)$/, (_, part) => {
        const last = Math.round(Number(part) * 255).toString(16)
        return `#000000${last.padStart(2, '0')}`
      })
    const token = new Map(
      [...root.matchAll(/(--[\w-]+): ([^;]+);/g)].map(([, name, value]) => [name!, short(value!)])
    )
    expect(token.size).toBeGreaterThan(100)
    const used = [...style.matchAll(/var\((--(?!ml-)[\w-]+)(?:,\s*([^()]*(?:\([^()]*\))?))?\)/g)]
    expect(used.length).toBeGreaterThan(100)
    const other = used
      .map(([, name, value]) => [name!, value?.trim(), token.get(name!)])
      .filter(([, value, light]) => value === undefined || value !== light)
    expect(other).toEqual([])
  })
})
