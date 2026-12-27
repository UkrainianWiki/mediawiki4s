import './page.css'
import { goTo, open, type Needs } from './main.ts'
import type { Mw } from './mw.ts'

// Written here by the build, from the editor's sources.
declare const __NEEDS__: Needs

const { mw } = window as unknown as { mw: Mw }
mw.monumentLists = { open: asked => open(mw, asked, __NEEDS__), goTo }
