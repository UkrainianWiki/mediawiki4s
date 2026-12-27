import { start, type Lists, type Texts } from './loader.ts'
import type { Mw } from './mw.ts'

// Both are written here by the build, from `config/` and the texts.
declare const __LISTS__: Lists[]
declare const __TEXTS__: Record<string, Texts>

// Only while the file itself runs does the document tell which script that is.
const own = document.currentScript as HTMLScriptElement | null
start((window as unknown as { mw: Mw }).mw, __LISTS__, __TEXTS__, own ? own.src : undefined)
