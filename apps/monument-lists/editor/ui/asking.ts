// What the warnings of a row offer to do, the same in the table, in the form and on a phone.
import type { ListConfig } from '../../config/lists.ts'
import { shownText } from '../checks.ts'
import type { Msg } from '../i18n/messages.ts'
import { nextId } from '../ids.ts'
import type { Sign } from '../signs.ts'
import type { ListFinding, Offer, RowView } from '../state/useList.ts'
import type { Action } from './actions.ts'
import { fixLabel } from './broken.ts'

export interface Asked {
  findings: () => readonly ListFinding[]
  rows: () => readonly RowView[]
  config: ListConfig
  msg: Msg
  numberOf: (key: number) => number
  /** The fixes of a finding that is a sign. */
  offers: (finding: ListFinding) => Offer[]
  apply: (offers: Offer[]) => void
  commit: (key: number, field: string, value: string) => void
  go: (key: number) => void
}

export function asking({ findings, rows, config, msg, numberOf, offers, ...done }: Asked) {
  /** The fixes of one finding, each found again as it is taken, the page being another by then. */
  function fixesFor(finding: ListFinding): Action[] {
    const same = ({ fix }: Offer) => JSON.stringify([fix.kind, fix.values])
    // By what it says: its places move as the page is mended above it.
    const told = ({ row, kind, field, sign }: ListFinding) =>
      JSON.stringify([row, kind, field, sign?.kind, sign?.text])
    const anew = () => findings().find(one => told(one) === told(finding))
    return offers(finding).map(offer => ({
      label: fixLabel(msg, offer.sign, offer.fix),
      // Not said again where the label says what goes.
      description: ((): string | undefined => {
        const { loses } = offer.fix
        if (loses === undefined || fixLabel(msg, offer.sign, offer.fix).includes(loses)) {
          return undefined
        }
        return msg('fix-loses', loses)
      })(),
      safe: offer.fix.safe,
      preview: offer.fix,
      run: () => {
        const found = anew()
        const now = found && offers(found).find(one => same(one) === same(offer))
        // Nothing where the fault is gone, which the person is told.
        done.apply(now ? [now] : [])
      }
    }))
  }

  function twiceActions({ row, field, other }: ListFinding): Action[] {
    const goes = {
      label: msg('fix-go', msg('row-ref', numberOf(other!))),
      safe: false,
      run: () => done.go(other!)
    }
    const idOf = (view: RowView): string => shownText(view.values.get(field!) ?? '')
    const freeNow = (): string | undefined => {
      const view = rows().find(one => one.key === row)
      return view && nextId(idOf(view), rows().map(idOf), config)
    }
    const free = freeNow()
    if (free === undefined) return [goes]
    const run = (): void => {
      const still = findings().some(one => one.row === row && one.kind === 'id-twice')
      if (still && freeNow() === free) done.commit(row!, field!, free)
      else done.apply([])
    }
    const takes = { label: msg('fix-next-id', free), safe: false, run }
    return [goes, takes]
  }

  /** The id proposed to a new row, written only when the person takes it; a search to repeat. */
  function proposedActions({ row, field, proposal, search, retry }: ListFinding): Action[] {
    const again = retry ? [{ label: msg('id-search-again'), safe: false, run: retry }] : []
    if (proposal === undefined) return again
    const run = (): void => {
      const now = findings().find(one => one.row === row && one.kind === 'id-missing')
      if (now?.proposal === proposal) done.commit(row!, field!, proposal)
      else done.apply([])
    }
    const label = msg(search === 'found' ? 'fix-next-id-checked' : 'fix-next-id', proposal)
    return [{ label, safe: false, run }, ...again]
  }

  const actions = (finding: ListFinding): Action[] => {
    if (finding.sign) return fixesFor(finding)
    return finding.kind === 'id-twice' ? twiceActions(finding) : proposedActions(finding)
  }

  /**
   * The ways to mend what is told at a field, or without a field at the row as a whole, which
   * takes the faults of the fields that are not among those shown.
   */
  function ask(key: number, shown: ReadonlySet<string>, field?: string): Action[] {
    const here = (finding: ListFinding): boolean =>
      field === undefined
        ? finding.field === undefined || !shown.has(finding.field)
        : finding.field === field
    return findings()
      .filter(finding => finding.row === key && here(finding))
      .flatMap(actions)
  }

  // By what it says and not by itself: a row that looks the same keeps the sign it was drawn with.
  function askSign(key: number, sign: Sign): Action[] {
    const told = JSON.stringify(sign)
    const finding = findings().find(
      one => one.row === key && one.sign && JSON.stringify(one.sign) === told
    )
    return finding ? fixesFor(finding) : []
  }

  return { ask, askSign }
}
