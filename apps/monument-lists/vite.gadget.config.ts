// The files for a wiki, one at a time: `--mode loader` and `--mode editor` (`npm run build:gadget`).
import { globSync, readFileSync } from 'node:fs'

import vue from '@vitejs/plugin-vue'
import * as codex from '@wikimedia/codex'
import { defineConfig, type Plugin } from 'vite'

import { countries } from './config/lists.ts'
import en from './editor/i18n/en.json' with { type: 'json' }
import uk from './editor/i18n/uk.json' with { type: 'json' }
import { headOf } from './gadget/bundle/head.ts'
import { codexUsed } from './gadget/bundle/needs.ts'
import { stable } from './gadget/bundle/stable.ts'

const lists = countries.map(({ wiki, namespaces, templates }) => ({
  wiki,
  namespaces,
  rows: templates.row
}))
const buttonTexts = (texts: typeof en) => ({
  edit: texts['script-edit'],
  loading: texts['script-loading'],
  failed: texts['script-failed'],
  old: texts['script-old'],
  editing: texts['script-editing']
})

/** Puts the names that the modules take of Vue, and what is asked of Codex, into the file. */
function needs(): Plugin {
  const names = new Set<string>()
  return {
    name: 'needs',
    enforce: 'post',
    transform(code, id) {
      if (id.includes('/node_modules/')) return
      for (const [, list] of code.matchAll(/import\s*\{([^}]*)\}\s*from\s*["']vue["']/g)) {
        for (const one of list!.split(',')) if (one.trim()) names.add(one.trim().split(/\s/)[0]!)
      }
    },
    renderChunk(code) {
      const files = globSync('editor/**/*.vue').map(file => readFileSync(file, 'utf8'))
      const found = { vue: [...names].sort(), codex: codexUsed(files, codex) }
      return { code: code.replace('__NEEDS__', JSON.stringify(found)), map: null }
    }
  }
}

/**
 * The head of the file, and around all of it the wiki's mark that nothing within is wikitext: a
 * wiki reads the pages of scripts and styles for signatures, links and templates too. The script
 * is written so that a wiki saves it as it is; the style has nothing that would change.
 */
function forWiki(): Plugin {
  const wrapped = (code: string, head: string): string =>
    `/* <nowiki>\n${head}\n*/\n${safe(code).trim()}\n/* </nowiki> */\n`
  return {
    name: 'for-wiki',
    enforce: 'post',
    generateBundle: {
      order: 'post',
      handler(_, bundle) {
        const files = Object.values(bundle)
        const head = headOf(files.flatMap(file => (file.type === 'chunk' ? file.moduleIds : [])))
        for (const file of files) {
          if (file.type === 'chunk') file.code = wrapped(stable(file.code), head)
          else file.source = wrapped(String(file.source), headOf([]))
        }
      }
    }
  }
}

/** In a string, a template and a regular expression alike `\/` is the same as `/`. */
const safe = (code: string): string => code.replace(/<\/(?=nowiki|script)/gi, '<\\/')

export default defineConfig(({ mode }) => {
  const loader = mode === 'loader'
  return {
    plugins: loader ? [forWiki()] : [vue(), needs(), forWiki()],
    define: loader
      ? {
          __LISTS__: JSON.stringify(lists),
          __TEXTS__: JSON.stringify({ en: buttonTexts(en), uk: buttonTexts(uk) })
        }
      : {},
    build: {
      outDir: 'dist/gadget',
      emptyOutDir: loader,
      // MediaWiki 1.47 replaces a script that is newer with an error (ResourceLoader's Module.php).
      target: 'es2019',
      // CSS has no such validator, and is written for the browsers that the editor needs anyway.
      cssTarget: 'es2022',
      cssCodeSplit: false,
      rolldownOptions: {
        input: loader ? 'gadget/loader.entry.ts' : 'gadget/main.entry.ts',
        external: ['vue', '@wikimedia/codex'],
        output: {
          format: 'iife',
          entryFileNames: loader ? 'loader.js' : 'monument-lists.js',
          assetFileNames: 'monument-lists[extname]',
          // The same in a page's script and in a gadget: ResourceLoader's own.
          globals: {
            vue: 'mw.loader.require("vue")',
            '@wikimedia/codex': 'mw.loader.require("@wikimedia/codex")'
          }
        }
      }
    }
  }
})
