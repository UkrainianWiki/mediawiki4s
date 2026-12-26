// What is wrong with the rows as they would be saved: the warnings of the checks, and the refusal
// of applyChanges, which stops the save.
import type { ListConfig } from '../../config/lists.ts'
import { check, type Finding, type Known } from '../checks.ts'
import type { ChangeError, Layout } from '../wikitext/change.ts'
import { refusalOf } from './conflicts.ts'
import type { Entry, Sheet } from './rows.ts'
import type { RowView } from './views.ts'

export interface ListFinding extends Omit<Finding, 'row' | 'kind'> {
  /** The key of the row; none when it is of the whole page. */
  row?: number
  kind: Finding['kind'] | 'change-refused'
  reason?: ChangeError['reason']
}

export function findingsOf(
  sheet: Sheet,
  rows: RowView[],
  entries: Entry[],
  written: Layout,
  config: ListConfig,
  known: Known
): ListFinding[] {
  const checked = rows.map(({ key, values, changed }) => ({
    row: key,
    values: values as Map<string, string>,
    changed: changed as Set<string>
  }))
  const found: ListFinding[] = check(checked, config, known)
  const refusal = refusalOf(sheet, entries.map(entry => entry.change), written)
  if (!refusal) return found
  const { change, reason } = refusal
  const own = entries.find(entry => entry.change === change)?.key
  const row = own ?? (change && change.kind !== 'add' ? sheet.first + change.row : undefined)
  const field = change?.kind === 'set' ? change.field : undefined
  // The checks have told of an unsafe value already, and in more detail.
  if (reason === 'value' && found.some(f => f.kind === 'value-unsafe' && f.row === row)) {
    return found
  }
  const refused: ListFinding = {
    ...(row !== undefined && { row }),
    ...(field !== undefined && { field }),
    kind: 'change-refused',
    reason,
    stops: true
  }
  return [...found, refused]
}
