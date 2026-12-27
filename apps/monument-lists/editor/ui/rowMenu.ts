// What the menu of a row offers, the same in the table, in the list of a phone and in the form.
import type { MenuButtonItemData } from '@wikimedia/codex'
import type { InjectionKey } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import type { MessageKey, Msg } from '../i18n/messages.ts'
import type { Blocked, RowBlocks, RowView } from '../state/useList.ts'
import { idIn } from './notes.ts'

export type RowAction = keyof RowBlocks | 'restore' | 'wikidata'

/** How a row's menu reaches the list, wherever in the editor it stands. */
export interface Rows {
  items: (key: number) => MenuButtonItemData[]
  run: (key: number, action: RowAction) => void
  addAtEnd: (table: number) => void
  /** Why no row can be changed now, in words; nothing where they can. */
  closed: () => string | undefined
  /** Whether the page has another title now, so that nothing written here would be found. */
  moved?: () => boolean
}

export const rowsKey: InjectionKey<Rows> = Symbol('rows')

const entries: [keyof RowBlocks, MessageKey][] = [
  ['add', 'row-add-below'],
  ['addEnd', 'row-add-end'],
  ['duplicate', 'row-duplicate'],
  ['up', 'row-up'],
  ['down', 'row-down'],
  ['toSection', 'row-to-section'],
  ['remove', 'row-remove']
]

/** Why something cannot be done, in words. */
export function blockedText(msg: Msg, why: Blocked, view?: RowView, config?: ListConfig): string {
  if (why.kind !== 'held') return msg(`row-why-${why.kind}`)
  const held = view?.locked?.rows ?? []
  const ids = held.slice(0, 3).map((text, at) => (config && idIn(text, config)) ?? `${at + 1}`)
  return msg('row-holds', why.count, held.length > 3 ? `${ids.join(', ')}, …` : ids.join(', '))
}

export function menuItems(
  msg: Msg,
  view: RowView,
  blocks: RowBlocks,
  config: ListConfig,
  closed?: string
): MenuButtonItemData[] {
  const made: MenuButtonItemData[] = entries.map(([value, label]) => {
    const why = blocks[value]
    const note = value === 'duplicate' ? msg('row-duplicate-note') : undefined
    const description = closed ?? (why ? blockedText(msg, why, view, config) : note)
    const disabled = !!closed || !!why
    return { value, label: msg(label), ...(description && { description }), disabled }
  })
  // Looking is always possible; only a copied value changes the row.
  if (config.fields.some(field => field.kind === 'wikidata')) {
    made.push({ value: 'wikidata', label: msg('row-wikidata') })
  }
  return made
}
