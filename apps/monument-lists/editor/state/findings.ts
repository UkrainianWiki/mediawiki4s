// What is wrong with the rows as they would be saved: the warnings of the checks, and the refusal
// of applyChanges, which stops the save.
import type { ListConfig } from '../../config/lists.ts'
import { check, shownText, type Finding, type Known } from '../checks.ts'
import { proposedId } from '../ids.ts'
import type { ChangeError, Layout } from '../wikitext/change.ts'
import { valueOf } from '../wikitext/page.ts'
import { refusalOf } from './conflicts.ts'
import { keyOf, type Entry, type Sheet } from './rows.ts'
import type { RowView } from './views.ts'

export interface ListFinding extends Omit<Finding, 'row' | 'kind'> {
  /** The key of the row; none when it is of the whole page. */
  row?: number
  kind: Finding['kind'] | 'change-refused' | 'id-used' | 'id-unchecked' | 'id-changed'
  reason?: ChangeError['reason']
  /** What the row is told by, where a refused removal has taken it from the screen. */
  gone?: string
  /** Of a new row without an id, one that it may be given. */
  proposal?: string
  /**
   * Of a proposal, or of one still to come: how far the search beyond the page has got. `lists`
   * and `candidate` tell what it could not ask.
   */
  search?: 'running' | 'found' | 'lists' | 'candidate'
  /** Of what is told as it is, and is no warning. */
  calm?: true
  /** Asks again what could not be asked. */
  retry?: () => void
  /** Of an id found elsewhere, changed or not checked, the id, and where it was found. */
  id?: string
  use?: { lists: string[]; pages: number; photos: number; files?: number; items: string[] }
}

/**
 * The id proposed for a new row: by the prefix of the nearest row of its section, above it first,
 * else by the one prefix of the whole page. None for a row that was read, or an id of several parts.
 */
function proposals(
  sheet: Sheet,
  rows: RowView[],
  config: ListConfig
): (key: number) => string | undefined {
  const [field, ...more] = config.idFields
  if (field === undefined || more.length > 0) return () => undefined
  let ids: string[] | undefined
  let used: string[] | undefined
  return key => {
    const at = rows.findIndex(row => row.key === key)
    const own = rows[at]
    if (!own?.added) return undefined
    ids ??= rows.map(row => shownText(row.values.get(field) ?? ''))
    // The id of a removed row, or one that was changed, is not to be given again.
    used ??= [...ids, ...sheet.page.rows.map(row => shownText(valueOf(row, field)))]
    const here = (i: number): boolean => rows[i]!.table === own.table
    const above = [...ids.keys()].slice(0, at).filter(here).reverse()
    const below = [...ids.keys()].slice(at + 1).filter(here)
    const near = [...above, ...below].map(i => ids![i]!)
    const prefix = (id: string): string => id.slice(0, config.idPrefixLength)
    const filled = used.filter(Boolean)
    const one = new Set(filled.map(prefix)).size === 1
    return proposedId(one ? [...near, ...filled] : near, used, config)
  }
}

export function findingsOf(
  sheet: Sheet,
  rows: RowView[],
  entries: Entry[],
  written: Layout,
  config: ListConfig,
  known: Known
): ListFinding[] {
  // A row to be removed has nothing to be told of it.
  rows = rows.filter(row => !row.removed)
  // The checks know a row by its place in the page's text, which the page's signs are told by; a
  // new row has a number past those.
  const keys: number[] = []
  let added = sheet.page.rows.length
  const checked = rows.map(({ key, row, values, changed }) => {
    const number = row ?? added++
    keys[number] = key
    return {
      row: number,
      values: values as Map<string, string>,
      changed: changed as Set<string>
    }
  })
  const propose = proposals(sheet, rows, config)
  const found: ListFinding[] = check(checked, config, known, sheet.page).map(finding => {
    const row = keys[finding.row]!
    const proposal = finding.kind === 'id-missing' ? propose(row) : undefined
    return {
      ...finding,
      row,
      ...(finding.other !== undefined && { other: keys[finding.other]! }),
      ...(proposal !== undefined && { proposal })
    }
  })
  const refusal = refusalOf(sheet, entries.map(entry => entry.change), written)
  if (!refusal) return found
  const { change, reason } = refusal
  const own = entries.find(entry => entry.change === change)?.key
  const row = own ?? (change && change.kind !== 'add' ? keyOf(sheet, change.row) : undefined)
  const field = change?.kind === 'set' ? change.field : undefined
  // The checks have told of an unsafe value already, and in more detail.
  if (reason === 'value' && found.some(f => f.kind === 'value-unsafe' && f.row === row)) {
    return found
  }
  // A row removed is shown no more: what is refused of it is told of the page.
  if (change?.kind === 'delete' && row !== undefined) {
    const { params } = sheet.page.rows[change.row]!
    const id = config.idFields
      .map(name => params.find(param => param.name === name)?.value)
      .find(Boolean)
    return [
      ...found,
      { kind: 'change-refused', reason, stops: true, gone: id ?? `${change.row + 1}` }
    ]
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
