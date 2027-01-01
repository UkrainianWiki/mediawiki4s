import type { PublishedFigureView, PublishedFindingView, RemarkView } from '../api/types'

/** A finding of a test: one programme's files, counted otherwise, but for what `of` says. */
export function finding(of: Partial<PublishedFindingView> = {}): PublishedFindingView {
  const made: PublishedFindingView = {
    key: '',
    kind: 'counted',
    part: 'result',
    level: 'programme',
    name: 'Example photos',
    direction: 'direction 1',
    metric: 'files',
    published: 100,
    counted: 140,
    namesAre: 'published',
    names: [],
    place: '2025 Results!B2',
    comments: [],
    small: false,
    remarks: [],
    figures: [],
    ...of
  }
  const { kind, part, level, name, direction, metric } = made
  return { ...made, key: made.key || [kind, part, level, name, direction, metric].join('|') }
}

/** A total of `direction 1` whose rows make more: those of `names` are left out, or taken away. */
export function total(
  kind: 'rows-left-out' | 'rows-taken-away' | 'target-sum',
  metric: string,
  published: number,
  counted: number,
  names: Record<string, number>,
  of: Partial<PublishedFindingView> = {}
): PublishedFindingView {
  return finding({
    kind,
    part: kind === 'target-sum' ? 'target' : 'result',
    level: 'rows',
    name: 'direction 1',
    metric,
    published,
    counted,
    names: Object.entries(names).map(([name, figure]) => ({ name, figure })),
    place: '2025 Results!B9',
    ...of
  })
}

export function remark(kind: RemarkView['kind'], of: Partial<RemarkView> = {}): RemarkView {
  return { kind, names: [], n: null, published: null, ours: null, metric: null, mark: null, ...of }
}

/** A published figure: one programme's files, but for what `of` says. */
export function figure(of: Partial<PublishedFigureView> = {}): PublishedFigureView {
  const made: PublishedFigureView = {
    id: '',
    part: 'result',
    level: 'programme',
    name: 'Example photos',
    direction: 'direction 1',
    metric: 'files',
    figure: 100,
    place: '2025 Results!B2',
    comment: null,
    sum: null,
    ours: null,
    ...of
  }
  const { part, level, name, direction, metric, place } = made
  return { ...made, id: made.id || [part, level, name, direction, metric, place].join('|') }
}
