// What the wiki beyond the page knows of ids. A new row's id is proposed from the page; where the
// wiki can be asked, the numbers that the lists have under its prefix are read first, then Commons
// and Wikidata are asked about the one above them. An id that a person types or changes is asked
// about once. Nothing is asked of an id that nobody touched, and one question runs at a time: the
// searches for a free id first, since a new row waits on them. A wiki that says it is too busy is
// asked no more until the person says to try again.
import { computed, onScopeDispose, shallowRef, watch } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { shownText } from '../checks.ts'
import { nextId as following } from '../ids.ts'
import type { ListFinding, RowView } from '../state/useList.ts'
import { WikiError } from '../wiki/api.ts'
import { idsOnLists, idTaken, nextId, type Apis, type Use } from '../wiki/lookups.ts'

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

/** The answers by which the wiki asks to be left alone. */
const tooBusy = (error: unknown): boolean =>
  error instanceof WikiError && /too-busy|ratelimited|maxlag/.test(error.code)

interface Job {
  run: () => Promise<void>
  /** Told in place of running while the wiki is too busy. */
  skip: () => void
}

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
  const searching: Job[] = []
  const checking: Job[] = []
  let running = false
  const busy = shallowRef(false)
  let closed = false
  onScopeDispose(() => (closed = true))

  function inTurn(queue: Job[], job: Job): void {
    queue.push(job)
    void work()
  }

  async function work(): Promise<void> {
    if (running) return
    running = true
    // So that all that is asked for at once is seen before the first is chosen.
    await Promise.resolve()
    let job: Job | undefined
    while (!closed && (job = searching.shift() ?? checking.shift())) {
      if (busy.value) job.skip()
      else await job.run()
    }
    running = false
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

  /** The ids that a check has found anywhere: none of them is offered. */
  const inUse = computed(() =>
    [...uses.value].flatMap(([id, use]) =>
      typeof use === 'object' &&
      use.pages + use.lists.length + use.photos + (use.files ?? 0) + use.items.length > 0
        ? [id]
        : []
    )
  )

  /** The page's proposal, raised above what has been found in use. */
  function raised(proposal: string, used: readonly string[]): string | undefined {
    const all = [...used, ...inUse.value]
    return all.length ? following(proposal, [...onPage(), ...all], config) : proposal
  }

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
    let asking: 'lists' | 'candidate' = 'lists'
    const failed = (): void => put(key, { used: [...used], failed: asking })
    const run = async (): Promise<void> => {
      try {
        let found = listed.get(prefix)
        if (!found) {
          const { ids, complete } = await idsOnLists(apis, config, prefix)
          ids.forEach(id => used.add(id))
          if (!complete) return failed()
          listed.set(prefix, (found = ids))
        }
        found.forEach(id => used.add(id))
        asking = 'candidate'
        const known = [...onPage(), ...used, ...inUse.value]
        const free = await nextId(apis, config, prefix, known, series, id => used.add(id))
        // Found free, it is not asked about again when it is taken.
        tell(free, { pages: 0, lists: [], photos: 0, items: [] })
        put(key, { used: [...used], free })
      } catch (error) {
        if (tooBusy(error)) busy.value = true
        failed()
      }
    }
    inTurn(searching, { run, skip: failed })
  }

  function searchAgain(proposal: string): void {
    busy.value = false
    const { key } = seriesOf(proposal)
    put(key, { used: searchOf(key).used })
    search(proposal)
  }

  watch(
    () => [findings(), searches.value, inUse.value] as const,
    ([all]) => {
      if (!can) return
      for (const { proposal } of all) {
        if (proposal === undefined) continue
        const { running, failed, free } = searchOf(seriesOf(proposal).key)
        // Again only when the one found has been given to a row.
        const taken = free !== undefined && (onPage().includes(free) || inUse.value.includes(free))
        if (!running && !failed && (free === undefined || taken)) {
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

  /** The ids that rows had and the page will have no more, by those rows. */
  const former = computed(() => {
    if (!can || more.length > 0 || field === undefined) return []
    const all = rows()
    const still = new Set(all.filter(row => !row.removed).map(idIn))
    return all.flatMap(row => {
      if (!row.removed && !row.changed.has(field)) return []
      const [id = ''] = read(row)
      return id !== '' && !still.has(id) && (shape?.test(id) ?? true)
        ? [{ id, ...(!row.removed && { row: row.key }) }]
        : []
    })
  })
  const asking = computed(() => [...touched.value, ...former.value])

  function check(id: string): void {
    tell(id, 'running')
    const skip = (): void => tell(id, 'failed')
    const run = async (): Promise<void> => {
      try {
        tell(id, await idTaken(apis, config, id))
      } catch (error) {
        if (tooBusy(error)) busy.value = true
        skip()
      }
    }
    inTurn(checking, { run, skip })
  }

  /** How many rows have an id that could not be checked, or not searched for, the wiki busy. */
  const unchecked = computed(() => {
    if (!busy.value) return 0
    const unsearched = findings().filter(
      ({ proposal }) =>
        can && proposal !== undefined && searchOf(seriesOf(proposal).key).failed !== undefined
    )
    return asking.value.filter(({ id }) => uses.value.get(id) === 'failed').length +
      unsearched.length
  })

  /** Asks again all that a busy wiki left unasked. */
  function again(): void {
    busy.value = false
    for (const [key, search] of searches.value) if (search.failed) put(key, { used: search.used })
    for (const { id } of asking.value) if (uses.value.get(id) === 'failed') check(id)
  }

  watch(
    asking,
    all => {
      for (const { id } of all) if (!uses.value.has(id)) check(id)
    },
    { immediate: true }
  )

  const spaced = (name: string): string => name.replaceAll('_', ' ')

  /** That an id could not be checked, with the way to try again. */
  function failedOf(at: Pick<ListFinding, 'row' | 'field' | 'gone'>, id: string): ListFinding {
    // With the wiki busy there is one button for all of them.
    const retry = busy.value ? undefined : () => check(id)
    return { ...at, kind: 'id-unchecked', stops: false, id, ...(retry && { retry }) }
  }

  const elsewhere = computed((): ListFinding[] =>
    touched.value.flatMap(({ row, id }): ListFinding[] => {
      const use = uses.value.get(id)
      const at = { row, field: field!, stops: false }
      if (use === 'failed') return [failedOf(at, id)]
      if (use === undefined || use === 'running') return []
      const lists = use.lists.filter(name => spaced(name) !== spaced(title))
      // The page itself is found where it was read with the id.
      const own = asRead.value.has(id) ? 1 : 0
      const pages = Math.max(0, use.pages - use.lists.length - (use.lists.length ? 0 : own))
      const used = lists.length + pages + use.photos + (use.files ?? 0) + use.items.length
      // Files and an item are what a right id has: only other lists and pages speak against it.
      const calm = lists.length + pages === 0 ? ({ calm: true } as const) : {}
      return used ? [{ ...at, ...calm, kind: 'id-used', id, use: { ...use, lists, pages } }] : []
    })
  )

  const changed = computed((): ListFinding[] =>
    former.value.flatMap(({ row, id }): ListFinding[] => {
      const use = uses.value.get(id)
      const at = row === undefined ? { gone: id } : { row, field: field! }
      if (use === 'failed') return [failedOf(at, id)]
      if (typeof use !== 'object') return []
      const lists = use.lists.filter(name => spaced(name) !== spaced(title))
      const { photos, files = 0, items } = use
      if (lists.length + photos + files + items.length === 0) return []
      // The page's own hit is among the pages; which others there are is not certain.
      return [{ ...at, kind: 'id-changed', stops: false, id, use: { ...use, lists, pages: 0 } }]
    })
  )

  function searched(finding: ListFinding): ListFinding {
    const { proposal, ...rest } = finding
    if (proposal === undefined || !can) return finding
    const { running, failed, free, used } = searchOf(seriesOf(proposal).key)
    if (failed) {
      const next = raised(proposal, used)
      if (next === undefined) return rest
      const retry = busy.value ? {} : { retry: () => searchAgain(proposal) }
      return { ...finding, proposal: next, search: failed, ...retry }
    }
    return !running && free !== undefined && !onPage().includes(free) && !inUse.value.includes(free)
      ? { ...finding, proposal: free, search: 'found' }
      : { ...rest, search: 'running' }
  }

  return {
    findings: computed((): ListFinding[] => [
      ...findings().map(searched),
      ...elsewhere.value,
      ...changed.value
    ]),
    unchecked,
    again
  }
}
