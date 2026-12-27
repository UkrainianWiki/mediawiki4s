// What is told about the rows on the screen and what can be done about it: the same words and the
// same ways to mend, for the table, for a phone's list and for the form.
import { computed, type ComputedRef } from 'vue'

import type { Column } from '../fields.ts'
import type { RowView } from '../state/useList.ts'
import type { Action } from './actions.ts'
import { asking, type Asked } from './asking.ts'
import { brokenRow, signsByRow, signText, type Reading } from './broken.ts'
import { rowNotes, type RowNotes } from './notes.ts'

export interface Told {
  notes: ComputedRef<Map<number, RowNotes>>
  /** What a broken row shows. */
  broken: (row: RowView) => ReturnType<typeof brokenRow>
  /** The faults of a broken row, in words. */
  faults: (row: RowView) => string
  ask: (key: number, field?: string) => Action[]
  askSign: ReturnType<typeof asking>['askSign']
}

export function rowsTold(
  by: Asked & Omit<Reading, 'signs'> & {
    /** The columns shown: a warning of another field is told at the row. */
    columns: () => readonly Column[]
    language: () => string
  }
): Told {
  const { rows, findings, columns, config, language, msg, numberOf } = by
  const noted = rowNotes()
  const notes = computed(() =>
    noted(rows(), findings(), columns(), config, language(), msg, numberOf)
  )
  const signs = computed(() => signsByRow(findings()))
  const { wikitext, offset } = by
  const broken = (row: RowView) =>
    brokenRow(row, columns(), language(), { wikitext, offset, signs: key => signs.value.get(key) })
  const faults = (row: RowView): string =>
    broken(row)
      .signs.map(sign => signText(msg, sign))
      .join(' ')
  const names = computed(() => new Set(columns().map(column => column.field.name)))
  const { ask, askSign } = asking(by)
  return { notes, broken, faults, ask: (key, field) => ask(key, names.value, field), askSign }
}
