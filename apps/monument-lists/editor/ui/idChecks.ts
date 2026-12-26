// What the wiki beyond the page knows of ids. A new row's id is proposed from the page; where the
// wiki can be asked, the numbers that the lists have under its prefix are read first, then Commons
// and Wikidata are asked about the one above them. An id that a person types or changes is asked
// about once. Nothing is asked of an id that nobody touched, and one question runs at a time.
import { computed, onScopeDispose, shallowRef, watch } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { shownText } from '../checks.ts'
import { nextId as following } from '../ids.ts'
import type { ListFinding, RowView } from '../state/useList.ts'
import { idsOnLists, idTaken, nextId, type Apis } from '../wiki/lookups.ts'

/** The search for a free id of a series under a prefix. */
interface Search {
  running?: true
  /** The numbers found in use: none of them is offered. */
  used: readonly string[]
  /** What could not be asked: the lists, or whether the one above them is free. */
  failed?: 'lists' | 'candidate'
  /** The one that was found free everywhere. */
  free?: string
}

type Use = Awaited<ReturnType<typeof idTaken>>

export function useIdChecks(
  apis: Apis,
  config: ListConfig,
  title: string,
  findings: () => readonly ListFinding[],
  rows: () => readonly RowView[],
  /** The ids of a row as the page was read; none of a new row. */
  read: (row: RowView) => string[]
) {
  const { idFields, idPattern, idPrefixLength, idSeries, commonsTrackerCategory } = config
  const can = idPrefixLength !== undefined && idSeries && commonsTrackerCategory !== undefined
  const shape = idPattern === undefined ? undefined : new RegExp(idPattern)
  const [field, ...more] = idFields

  const searches = shallowRef<ReadonlyMap<string, Search>>(new Map())
  const uses = shallowRef<ReadonlyMap<string, Use | 'running' | 'failed'>>(new Map())
  let queue: Promise<unknown> = Promise.resolve()
  let closed = false
  onScopeDispose(() => (closed = true))
  const inTurn = (ask: () => Promise<void>): void => {
    queue = queue.then(() => (closed ? undefined : ask()))
  }

  const idIn = (row: RowView): string => shownText(row.values.get(field!) ?? '')
  const onPage = (): string[] =>
    rows()
      .flatMap(row => [idIn(row), ...read(row)])
      .filter(Boolean)
  const asRead = computed(() => new Set(rows().flatMap(read)))

  function seriesOf(id: string) {
    const prefix = id.slice(0, idPrefixLength)
    const number = Number(/\d+$/.exec(id)?.[0])
    const series = idSeries!.find(one => one.from <= number && number <= one.to) ?? idSeries![0]!
    return { key: `${prefix} ${series.from}`, prefix, series }
  }

  /** The page's proposal, raised above what has been found in use. */
  const raised = (proposal: string, used: readonly string[]): string | undefined =>
    used.length ? following(proposal, [...onPage(), ...used], config) : proposal

  const searchOf = (key: string): Search => searches.value.get(key) ?? { used: [] }
  const put = (key: string, search: Search): void => {
    searches.value = new Map(searches.value).set(key, search)
  }
  const tell = (id: string, use: Use | 'running' | 'failed'): void => {
    uses.value = new Map(uses.value).set(id, use)
  }

  /** The lists' numbers, read once for a prefix. */
  const listed = new Map<string, readonly string[]>()

  function search(proposal: string): void {
    const { key, prefix, series } = seriesOf(proposal)
    const used = new Set(searchOf(key).used)
    put(key, { running: true, used: [...used] })
    inTurn(async () => {
      try {
        let found = listed.get(prefix)
        if (!found) {
          const { ids, complete } = await idsOnLists(apis, config, prefix)
          ids.forEach(id => used.add(id))
          if (!complete) return put(key, { used: [...used], failed: 'lists' })
          listed.set(prefix, (found = ids))
        }
        found.forEach(id => used.add(id))
      } catch {
        return put(key, { used: [...used], failed: 'lists' })
      }
      try {
        const known = [...onPage(), ...used]
        const free = await nextId(apis, config, prefix, known, series, id => used.add(id))
        // Found free, it is not asked about again when it is taken.
        tell(free, { pages: 0, lists: [], photos: 0, items: [] })
        put(key, { used: [...used], free })
      } catch {
        put(key, { used: [...used], failed: 'candidate' })
      }
    })
  }

  function again(proposal: string): void {
    const { key } = seriesOf(proposal)
    put(key, { used: searchOf(key).used })
    search(proposal)
  }

  watch(
    () => [findings(), searches.value] as const,
    ([all]) => {
      if (!can) return
      for (const { proposal } of all) {
        if (proposal === undefined) continue
        const { running, failed, free } = searchOf(seriesOf(proposal).key)
        // Again only when the one found has been given to a row.
        if (!running && !failed && (free === undefined || onPage().includes(free))) {
          search(proposal)
        }
      }
    },
    { immediate: true }
  )

  /** The ids that a person has put in a row, by their rows. */
  const touched = computed(() =>
    can && more.length === 0 && field !== undefined
      ? rows().flatMap(row => {
          if (row.removed || (!row.added && !row.changed.has(field))) return []
          const id = idIn(row)
          return id !== '' && (shape?.test(id) ?? true) ? [{ row: row.key, id }] : []
        })
      : []
  )

  function check(id: string): void {
    tell(id, 'running')
    inTurn(async () => {
      try {
        tell(id, await idTaken(apis, config, id))
      } catch {
        tell(id, 'failed')
      }
    })
  }

  watch(
    touched,
    all => {
      for (const { id } of all) if (!uses.value.has(id)) check(id)
    },
    { immediate: true }
  )

  const spaced = (name: string): string => name.replaceAll('_', ' ')

  const elsewhere = computed((): ListFinding[] =>
    touched.value.flatMap(({ row, id }): ListFinding[] => {
      const use = uses.value.get(id)
      const at = { row, field: field!, stops: false }
      if (use === 'failed') {
        return [{ ...at, kind: 'id-unchecked', id, retry: () => check(id) }]
      }
      if (use === undefined || use === 'running') return []
      const lists = use.lists.filter(name => spaced(name) !== spaced(title))
      // The page itself is found where it was read with the id.
      const own = asRead.value.has(id) ? 1 : 0
      const pages = Math.max(0, use.pages - use.lists.length - (use.lists.length ? 0 : own))
      const used = lists.length + pages + use.photos + use.items.length
      return used
        ? [{ ...at, kind: 'id-used', id, use: { ...use, lists, pages } }]
        : []
    })
  )

  function searched(finding: ListFinding): ListFinding {
    const { proposal, ...rest } = finding
    if (proposal === undefined || !can) return finding
    const { running, failed, free, used } = searchOf(seriesOf(proposal).key)
    if (failed) {
      const next = raised(proposal, used)
      if (next === undefined) return rest
      return { ...finding, proposal: next, search: failed, retry: () => again(proposal) }
    }
    return !running && free !== undefined && !onPage().includes(free)
      ? { ...finding, proposal: free, search: 'found' }
      : { ...rest, search: 'running' }
  }

  return computed((): ListFinding[] => [...findings().map(searched), ...elsewhere.value])
}
