import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'

import type { Asked, Editor } from './mw.ts'
import { siblings, start, type Texts } from './loader.ts'
import { lists, madeUpMw } from './testing.ts'

const texts: Record<string, Texts> = {
  en: { edit: 'Edit the list', loading: 'Loading…', failed: 'It did not load.', old: 'Too old.', editing: 'Finish first.' },
  uk: { edit: 'Редагувати список', loading: 'Завантаження…', failed: 'Не завантажилося.', old: 'Застарий.', editing: 'Спершу завершіть.' }
}
const own =
  'https://uk.wikipedia.org/w/index.php?title=User:ExampleUser/monument-lists/loader.js&action=raw&ctype=text/javascript'

/** What waits is done: promises, and the tasks that a script's element answers in. */
const settle = async (): Promise<void> => {
  for (let i = 0; i < 5; i++) await new Promise(resolve => setTimeout(resolve))
}
const button = () => document.querySelector<HTMLElement>('#ca-monument-lists a, .ml-open-list')
const loaded = () => [
  ...document.querySelectorAll<HTMLScriptElement | HTMLLinkElement>('head script, head link')
]

/** Lets each sibling that was asked for arrive, or fail. */
function arrive(event: 'load' | 'error', of = loaded()): void {
  for (const element of of) element.dispatchEvent(new Event(event))
}

let stop: (() => void) | undefined
async function run(made: ReturnType<typeof madeUpMw>, from: string | undefined = own) {
  stop = start(made.mw, lists, texts, from)
  await settle()
  return made
}

beforeEach(() => {
  document.head.innerHTML = ''
  document.body.innerHTML =
    '<div id="p-views"><ul><li id="ca-edit"></li><li id="ca-history"></li></ul></div>' +
    '<div id="mw-content-text">The page</div>'
  history.replaceState(null, '', '/wiki/List')
  sessionStorage.clear()
})
afterEach(() => stop?.())

describe('the button', () => {
  test('stands among the actions of a page with a list, before its history', async () => {
    const made = await run(madeUpMw())
    expect(button()!.textContent).toBe('Edit the list')
    expect([...document.querySelectorAll('li')].map(item => item.id)).toEqual([
      'ca-edit',
      'ca-monument-lists',
      'ca-history'
    ])
    expect(made.requests).toEqual([
      expect.objectContaining({
        action: 'query',
        prop: 'templates',
        pageids: 7,
        tlnamespace: 10,
        tltitles: 'Template:Example row|Template:Old row'
      })
    ])
    expect(JSON.stringify(made.apis)).toContain('https://github.com/UkrainianWiki/mediawiki4s')
  })

  test.each([
    ['nobody is signed in', { wgUserName: null }],
    ['the account is a temporary one', { wgUserIsTemp: true }],
    ['the page is being edited', { wgAction: 'edit' }],
    ['no page is shown', { wgIsArticle: false }],
    ['a difference is shown', { wgDiffNewId: 101 }],
    ['the page is a redirect', { wgIsRedirect: true }],
    ['the namespace has no lists', { wgNamespaceNumber: 2 }],
    ['the page is no wikitext', { wgPageContentModel: 'javascript' }],
    ['the page does not exist', { wgArticleId: 0 }],
    ['an old revision is shown', { wgRevisionId: 100 }],
    ['the page cannot be edited', { wgIsProbablyEditable: false }],
    ['the wiki has no lists', { wgServerName: 'de.wikipedia.org' }]
  ])('is not there, and nothing is asked, where %s', async (_, page) => {
    const made = await run(madeUpMw(page))
    expect(button()).toBeNull()
    expect([made.modules, made.requests, made.told]).toEqual([[], [], []])
  })

  // Somebody else's site could lead the reader's clicks to an edit that they do not see.
  test('is not there, and nothing is asked, within a frame, whatever the address', async () => {
    vi.stubGlobal('self', {})
    history.replaceState(null, '', '/wiki/List#monument-lists')
    const open = vi.fn(() => Promise.resolve())
    const made = await run(madeUpMw({}, { editor: { open, goTo: () => {} } }))
    vi.unstubAllGlobals()
    expect(button()).toBeNull()
    expect([made.modules, made.requests, open.mock.calls]).toEqual([[], [], []])
  })

  test('is a link, as its neighbours are, since Space does not press one', async () => {
    await run(madeUpMw())
    expect(button()!.tagName).toBe('A')
    expect(button()!.hasAttribute('role')).toBe(false)
  })

  test('is not there on a page without the templates, and nothing is told', async () => {
    const answer = () => Promise.resolve({ query: { pages: [{ pageid: 7 }] } })
    const made = await run(madeUpMw({}, { answer }))
    expect(made.requests).toHaveLength(1)
    expect([button(), made.told]).toEqual([null, []])
  })

  test('is silently not there when the wiki does not answer or its page is odd', async () => {
    const made = await run(madeUpMw({}, { answer: () => Promise.reject(new Error('http')) }))
    expect([button(), made.told]).toEqual([null, []])
    const broken = madeUpMw()
    broken.mw.config.get = () => {
      throw new Error('odd')
    }
    expect(() => start(broken.mw, lists, texts, own)).not.toThrow()
  })

  test('is in the language of the reader', async () => {
    await run(madeUpMw({ wgUserLanguage: 'uk' }))
    expect(button()!.textContent).toBe('Редагувати список')
  })

  test('stands in the one portlet that a skin has, else above the text', async () => {
    document.body.innerHTML = '<div id="p-cactions"><ul></ul></div>'
    await run(madeUpMw())
    expect(document.querySelector('#p-cactions a')).not.toBeNull()
    stop!()
    document.body.innerHTML = '<div id="mw-content-text"></div>'
    await run(madeUpMw())
    expect(button()!.nextElementSibling!.id).toBe('mw-content-text')
  })

  test('has an icon of its own in Minerva, which shows no words', async () => {
    await run(madeUpMw({ skin: 'minerva' }))
    expect(document.querySelector('style')!.textContent).toContain('mask-image')
  })
})

describe('a click', () => {
  // A failure is told to whoever looks into the console too.
  beforeEach(() => void vi.spyOn(console, 'error').mockImplementation(() => {}))

  const editor = () => {
    const asked: Asked[] = []
    let close = (): void => {}
    const made: Editor = {
      goTo: () => {},
      open: one => {
        asked.push(one)
        return new Promise(resolve => (close = resolve))
      }
    }
    return { made, asked, close: () => close() }
  }

  test('loads the modules, then what lies beside the loader, and opens the editor once', async () => {
    const { made: opening, asked, close } = editor()
    const made = await run(madeUpMw())
    expect(made.modules.join()).not.toMatch(/vue|codex/)
    expect(loaded()).toEqual([])

    button()!.click()
    button()!.click()
    await settle()
    expect(button()!.textContent).toBe('Loading…')
    expect(made.modules.filter(names => names.includes('vue'))).toEqual([
      'vue,@wikimedia/codex,mediawiki.api,mediawiki.ForeignApi'
    ])
    const [style, script] = loaded()
    expect((style as HTMLLinkElement).href).toContain('monument-lists%2Fmonument-lists.css')
    expect((script as HTMLScriptElement).src).toContain('monument-lists%2Fmonument-lists.js')
    made.mw.monumentLists = opening
    arrive('load')
    await settle()
    expect(asked).toEqual([{ templates: ['Template:Example row'] }])
    button()!.click()
    await settle()
    expect(asked).toHaveLength(1)

    close()
    await settle()
    expect(button()!.textContent).toBe('Edit the list')
    button()!.click()
    await settle()
    expect(asked).toHaveLength(2)
    expect(loaded()).toHaveLength(2)
  })

  test('tells that the modules did not load, and works again', async () => {
    let fail = true
    const { made: opening, asked } = editor()
    const made = await run(
      madeUpMw(
        {},
        {
          using: names =>
            fail && names.includes('vue') ? Promise.reject(new Error('dependency')) : Promise.resolve()
        }
      )
    )
    button()!.click()
    await settle()
    expect([made.told, button()!.textContent]).toEqual([['It did not load.'], 'Edit the list'])
    fail = false
    button()!.click()
    await settle()
    made.mw.monumentLists = opening
    arrive('load')
    await settle()
    expect(asked).toHaveLength(1)
  })

  test.each([
    ['a file does not come', 'error' as const],
    ['a file came that is not the editor', 'load' as const]
  ])('tells it when %s, and leaves nothing behind', async (_, event) => {
    const made = await run(madeUpMw())
    button()!.click()
    await settle()
    arrive(event)
    await settle()
    expect(made.told).toEqual(['It did not load.'])
    expect(loaded()).toEqual([])
  })

  test('tells it when the loader does not know where it came from', async () => {
    const made = await run(madeUpMw(), 'https://uk.wikipedia.org/w/load.php?modules=user')
    button()!.click()
    await settle()
    expect([made.told, loaded()]).toEqual([['It did not load.'], []])
  })

  test('says in a browser that is too old that it is, and loads nothing', async () => {
    const made = await run(madeUpMw())
    const before = made.modules.length
    const { toSpliced } = Array.prototype
    Reflect.deleteProperty(Array.prototype, 'toSpliced')
    try {
      button()!.click()
      await settle()
    } finally {
      Object.defineProperty(Array.prototype, 'toSpliced', {
        value: toSpliced,
        configurable: true,
        writable: true
      })
    }
    expect([made.told, loaded(), made.modules.length]).toEqual([['Too old.'], [], before])
    expect(button()!.textContent).toBe('Edit the list')
  })

  test('says to finish the wiki’s own editing first, and opens nothing over it', async () => {
    const { made: opening, asked } = editor()
    const made = await run(madeUpMw({}, { editor: opening }))
    // What VisualEditor and its wikitext mode mark the page with, from the click to the end.
    document.documentElement.classList.add('ve-activated')
    button()!.click()
    location.hash = '#monument-lists=1'
    await settle()
    document.documentElement.classList.remove('ve-activated')
    expect([asked, made.told[0]]).toEqual([[], 'Finish first.'])
    button()!.click()
    await settle()
    expect(asked).toHaveLength(1)
  })

  test('takes the address that the page gives rather than its own', async () => {
    const from = 'https://example.org/w/index.php?title=Other/loader.js&action=raw'
    await run(madeUpMw({ monumentListsFrom: from }), 'https://uk.wikipedia.org/w/load.php')
    button()!.click()
    await settle()
    expect(document.head.querySelector('script')!.src).toContain('title=Other%2Fmonument-lists.js')
    document.head.querySelectorAll('script, link').forEach(one => one.dispatchEvent(new Event('error')))
    await settle()
  })

  test('takes the editor of a gadget from ResourceLoader and fetches nothing', async () => {
    const { made: opening, asked } = editor()
    const name = 'ext.gadget.monument-lists-editor'
    const made = madeUpMw({}, { registered: [name] })
    made.mw.loader.using = modules => {
      made.modules.push(modules.join(','))
      if (modules.includes(name)) made.mw.monumentLists = opening
      return Promise.resolve()
    }
    await run(made, undefined)
    button()!.click()
    await settle()
    expect([made.modules.at(-1), loaded(), asked.length]).toEqual([name, [], 1])
  })

  test('says in Minerva, where the button has no words, that it loads', async () => {
    const made = await run(madeUpMw({ skin: 'minerva' }))
    button()!.click()
    await settle()
    expect(made.told).toEqual(['Loading…'])
    expect(button()!.title).toBe('Loading…')
    expect(made.closed).toEqual([])
  })

  test('and takes that away once the editor is there, over which it would lie', async () => {
    const open = () => new Promise<void>(() => {})
    const made = await run(madeUpMw({ skin: 'minerva' }, { editor: { open, goTo: () => {} } }))
    button()!.click()
    await settle()
    expect([made.told, made.closed]).toEqual([['Loading…'], ['Loading…']])
  })
})

describe('the address', () => {
  const opened = async (hash: string, page = {}) => {
    history.replaceState(null, '', `/wiki/List${hash}`)
    const open = vi.fn(() => Promise.resolve())
    const goTo = vi.fn()
    const made = await run(madeUpMw(page, { editor: { open, goTo } }))
    return { open, goTo, made }
  }
  const templates = ['Template:Example row']

  test.each([
    ['#monument-lists', undefined],
    ['#monument-lists=', undefined],
    ['#monument-lists=99-999-0001', '99-999-0001'],
    ['#monument-lists=%D0%90%201', 'А 1'],
    ['#monument-lists=%3Cimg%20src%3Dx%20onerror%3Dalert(1)%3E', '<img src=x onerror=alert(1)>'],
    // It does not decode, and is taken as it stands.
    ['#monument-lists=%E0%A4%A', '%E0%A4%A']
  ])('%s opens the editor', async (hash, id) => {
    const { open } = await opened(hash)
    expect(open.mock.calls).toEqual([[id === undefined ? { templates } : { templates, id }]])
    expect(document.querySelector('img')).toBeNull()
  })

  test.each(['', '#monument-lists-other', '#History'])('%j opens nothing', async hash => {
    expect((await opened(hash)).open).not.toHaveBeenCalled()
  })

  test('opens nothing on a page without a button', async () => {
    const { open, made } = await opened('#monument-lists', { wgIsProbablyEditable: false })
    expect(open).not.toHaveBeenCalled()
    expect(made.requests).toEqual([])
  })

  test('opens the editor from a link on the page itself', async () => {
    const { open } = await opened('')
    history.replaceState(null, '', '/wiki/List#monument-lists=99-999-0002')
    window.dispatchEvent(new HashChangeEvent('hashchange'))
    await settle()
    expect(open.mock.calls).toEqual([[{ templates, id: '99-999-0002' }]])
  })
})

describe('another address while the editor is there', () => {
  const templates = ['Template:Example row']
  const goesTo = async (hash: string) => {
    history.replaceState(null, '', `/wiki/List${hash}`)
    window.dispatchEvent(new HashChangeEvent('hashchange'))
    await settle()
  }

  test('takes the open editor to its row', async () => {
    const open = vi.fn(() => new Promise<void>(() => {}))
    const goTo = vi.fn()
    await run(madeUpMw({}, { editor: { open, goTo } }))
    await goesTo('#monument-lists=99-999-0001')
    await goesTo('#monument-lists=99-999-0002')
    await goesTo('#monument-lists')
    await goesTo('#History')
    expect(open.mock.calls).toEqual([[{ templates, id: '99-999-0001' }]])
    expect(goTo.mock.calls).toEqual([['99-999-0002']])
  })

  test('is the one that an editor still loading opens at', async () => {
    const open = vi.fn(() => Promise.resolve())
    const made = await run(madeUpMw())
    await goesTo('#monument-lists=99-999-0001')
    await goesTo('#monument-lists=99-999-0002')
    made.mw.monumentLists = { open, goTo: () => {} }
    arrive('load')
    await settle()
    expect(open.mock.calls).toEqual([[{ templates, id: '99-999-0002' }]])
  })
})

describe('the siblings of the loader', () => {
  test('are pages beside it, the style with its own type', () => {
    const { script, style } = siblings(`${own}&oldid=5`)!
    const [js, css] = [new URL(script), new URL(style)]
    expect(js.searchParams.get('title')).toBe('User:ExampleUser/monument-lists/monument-lists.js')
    expect(js.searchParams.get('ctype')).toBe('text/javascript')
    expect(css.searchParams.get('title')).toBe('User:ExampleUser/monument-lists/monument-lists.css')
    expect(css.searchParams.get('ctype')).toBe('text/css')
    expect(js.searchParams.has('oldid')).toBe(false)
  })

  test('are files beside it', () => {
    expect(siblings('https://example.org/a/loader.js?1')).toEqual({
      script: 'https://example.org/a/monument-lists.js?1',
      style: 'https://example.org/a/monument-lists.css?1'
    })
  })

  test('are not known without an address of the loader', () => {
    expect([siblings(undefined), siblings('https://example.org/w/load.php?a=b')]).toEqual([
      undefined,
      undefined
    ])
  })
})

test('what the editor told before the page was read anew is shown once', async () => {
  sessionStorage.setItem('monument-lists-told', 'Kept.')
  expect((await run(madeUpMw())).told).toEqual(['Kept.'])
  stop!()
  expect((await run(madeUpMw())).told).toEqual([])
})
