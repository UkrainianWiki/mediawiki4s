// Reading the revisions of a page and saving it.
import { plainText, WikiError, type Params, type WikiApi } from './api.ts'

export interface Revision {
  title: string
  /** The number of its page, which stays when the page gets another title. */
  page: number
  /** The number of its namespace, where the wiki told it. */
  namespace?: number
  id: number
  text: string
}

/** A page as it is now, by the number it was opened under. */
export interface Now {
  revision: Revision
  /** The page leads to another, its text being no list any more. */
  redirect?: true
  /** The page is protected from the edits of the account that reads it. */
  locked?: true
  /** The page that was opened is gone, and this is another one under its title. */
  remade?: true
}

/**
 * How a save ended. `over` is there when the page was not edited straight over the revision read:
 * it is the revision that was edited, saved by somebody, maybe the same account, between the
 * question and the save and merged by the wiki.
 * Either way the stored text may differ from the one sent, so the page is read again before the
 * next save.
 */
export type Saved =
  | { kind: 'saved'; revision: number; over?: number; untagged?: true }
  | { kind: 'unchanged' }
  | { kind: 'stale' }
  /** `partial`: by a block of some pages alone. */
  | { kind: 'refused'; code: string; message: string; partial?: true }

/**
 * A save that may have been made or not: the edit was asked for and no answer told how it ended.
 * So is one that the wiki answered with a failure of its own, which may come after the edit was made.
 * A failed fetch of the token, before the edit was sent, is reported as this too, since mw.Api
 * does not tell the two apart.
 */
export class UnknownOutcome extends Error {
  /** The wiki did answer, and its answer does not tell. */
  readonly answered: boolean

  constructor(why: string, cause?: unknown) {
    super(`the outcome of the save is unknown: ${why}`, { cause })
    this.name = 'UnknownOutcome'
    this.answered = cause === undefined || cause instanceof WikiError
  }
}

/** The most revisions between two that are fetched. */
const mostBetween = 50

const content = { prop: 'revisions', rvprop: 'ids|content', rvslots: 'main' }

interface Answered {
  revid: number
  /** Absent when hidden from the reader, as `comment` is. */
  user?: string
  comment?: string
  /** The text is hidden from the reader. */
  sha1hidden?: boolean
  /** Without content when the text is hidden from the reader. */
  slots?: { main: { content?: string } }
}

interface PageAnswered {
  pageid: number
  ns?: number
  title: string
  missing?: boolean
  invalid?: boolean
  special?: boolean
  redirect?: boolean
  lastrevid?: number
  revisions?: Answered[]
  protection?: { type: string }[]
  actions?: { edit?: boolean }
}

interface PageAnswer {
  /** Absent for an empty title. */
  query?: {
    /** Absent for a title of another wiki. */
    pages?: PageAnswered[]
    badrevids?: object
    userinfo?: { name: string }
  }
  continue?: Params
}

function pageOf(answer: PageAnswer): PageAnswered & { revisions: Answered[] } {
  if (answer.query?.badrevids) throw new WikiError('nosuchrevid', 'no such revision')
  const page = answer.query?.pages?.[0]
  if (!page || page.invalid) throw new WikiError('invalidtitle', 'not a title of a page')
  if (page.special) throw new WikiError('specialpage', `${page.title} is a special page`)
  if (page.missing) throw new WikiError('missingtitle', 'no such page')
  return { ...page, revisions: page.revisions ?? [] }
}

function revisionOf({ title, pageid, ns, revisions }: ReturnType<typeof pageOf>): Revision {
  const { revid, slots } = revisions[0]!
  const text = slots?.main.content
  if (text === undefined) throw new WikiError('texthidden', `no text of ${revid}`)
  return { title, page: pageid, ...(ns !== undefined && { namespace: ns }), id: revid, text }
}

const isMissing = (error: unknown): boolean =>
  error instanceof WikiError && error.code === 'missingtitle'

/**
 * The newest revision of a page. It is asked for by the page's number where that is known, as its
 * title may be another by now; where that page is gone, by the title it had.
 */
export async function readNow(api: WikiApi, title: string, page?: number): Promise<Now> {
  const ask = async (which: Params): Promise<ReturnType<typeof pageOf>> =>
    pageOf(
      await api.get({
        action: 'query',
        ...which,
        ...content,
        prop: 'revisions|info',
        inprop: 'protection',
        intestactions: 'edit'
      })
    )
  let found
  let remade = false
  try {
    found = await ask(page ? { pageids: page } : { titles: title })
  } catch (error) {
    if (!page || !isMissing(error)) throw error
    found = await ask({ titles: title })
    remade = true
  }
  const { redirect, protection = [], actions } = found
  const locked = actions?.edit === false && protection.some(({ type }) => type === 'edit')
  return {
    revision: revisionOf(found),
    ...(redirect && { redirect }),
    ...(locked && { locked }),
    ...(remade && { remade })
  }
}

/** The revision with a number, of whatever page, or the newest one of a title. */
export async function readRevision(api: WikiApi, which: number | string): Promise<Revision> {
  const named: Params = typeof which === 'number' ? { revids: which } : { titles: which }
  return revisionOf(pageOf(await api.get({ action: 'query', ...named, ...content })))
}

/** Whether a page is still as it was read: under its title, with the same newest revision. */
async function isNewest(api: WikiApi, { title, page, id }: Revision): Promise<boolean> {
  try {
    const now = pageOf(await api.get({ action: 'query', prop: 'info', pageids: page }))
    return now.title === title && now.lastrevid === id
  } catch (error) {
    if (isMissing(error)) return false
    throw error
  }
}

/** Whether there is no page of a number any more. */
export async function isGone(api: WikiApi, page: number): Promise<boolean> {
  try {
    pageOf(await api.get({ action: 'query', prop: 'info', pageids: page }))
    return false
  } catch (error) {
    if (isMissing(error)) return true
    throw error
  }
}

/** Who saved a page after one revision and up to another. */
export interface Savers {
  /** The two, to compare; the first is left out where the wiki would not show it. */
  from?: number
  to: number
  /** The accounts and addresses as the wiki names them, each once, the earliest first. */
  names: string[]
  /** The reader is one of them, and is not among the names. */
  own?: true
  /** The wiki does not show the name of one. */
  hidden?: true
  /** False where there are more saves than were listed. */
  all: boolean
}

function saversOf({ query, continue: more }: PageAnswer, after: number, to: number): Savers {
  const { revisions } = pageOf({ query })
  const reader = query?.userinfo?.name
  const first = revisions.find(({ revid }) => revid === after)
  const users = revisions.filter(one => one !== first).map(({ user }) => user)
  const names = users.filter(user => user !== undefined && user !== reader) as string[]
  return {
    ...(first && !first.sha1hidden && { from: after }),
    to,
    names: [...new Set(names)],
    ...(reader !== undefined && users.includes(reader) && { own: true }),
    ...(users.includes(undefined) && { hidden: true }),
    all: more === undefined
  }
}

/** The revisions of a page from one to another, the two among them, and who made them. */
const listing = (api: WikiApi, title: string, after: number, until: number): Promise<PageAnswer> =>
  api.get({
    action: 'query',
    prop: 'revisions',
    titles: title,
    // The hash is there for what it says of a hidden text.
    rvprop: 'ids|user|sha1',
    rvdir: 'newer',
    rvstartid: after,
    rvendid: until,
    // The two ends and one too many.
    rvlimit: mostBetween + 3,
    // Who reads, to be told from the others.
    meta: 'userinfo'
  })

/** Who saved a page after one revision and up to another. */
export const saversBetween = async (
  api: WikiApi,
  title: string,
  after: number,
  until: number
): Promise<Savers> => saversOf(await listing(api, title, after, until), after, until)

/**
 * The revisions of a page after one and before another, oldest first, and who made them and the
 * last. The versions are null when they are more than 50, or when the text of one of them is hidden
 * from the reader: a list with a gap is not given.
 */
export async function revisionsBetween(
  api: WikiApi,
  title: string,
  after: number,
  until: number
): Promise<{ versions: Revision[] | null; savers: Savers }> {
  // The ids first, so that nothing is fetched when there are too many.
  const listed = await listing(api, title, after, until)
  const savers = saversOf(listed, after, until)
  const ids = pageOf(listed)
    .revisions.map(revision => revision.revid)
    .filter(id => id !== after && id !== until)
  if (listed.continue || ids.length > mostBetween) return { versions: null, savers }
  if (ids.length === 0) return { versions: [], savers }
  const texts = new Map<number, Revision>()
  const asked = { action: 'query', revids: ids.join('|'), ...content }
  // Long texts come in several answers.
  let more: Params | undefined = {}
  while (more) {
    const answer: PageAnswer = await api.get({ ...asked, ...more })
    const { pageid: page, revisions } = pageOf(answer)
    for (const { revid: id, slots } of revisions) {
      const text = slots?.main.content
      if (text !== undefined) texts.set(id, { title, page, id, text })
    }
    more = answer.continue
  }
  const versions = ids.every(id => texts.has(id)) ? ids.map(id => texts.get(id)!) : null
  return { versions, savers }
}

/** A revision by who made it and with what summary; neither where it is hidden from the reader. */
export interface Signed {
  id: number
  user?: string
  comment?: string
}

/**
 * The revisions of a page after one up to another, oldest first, with their users and summaries.
 * `all` is false where the wiki did not list them all at once.
 */
export async function savesSince(
  api: WikiApi,
  title: string,
  after: number,
  until: number
): Promise<{ revisions: Signed[]; all: boolean }> {
  const answer: PageAnswer = await api.get({
    action: 'query',
    prop: 'revisions',
    titles: title,
    rvprop: 'ids|user|comment',
    rvdir: 'newer',
    rvstartid: after,
    rvendid: until,
    rvlimit: 'max'
  })
  const revisions = pageOf(answer)
    .revisions.filter(({ revid }) => revid !== after)
    .map(({ revid: id, user, comment }) => ({ id, user, comment }))
  return { revisions, all: answer.continue === undefined }
}

interface Edited {
  edit?: {
    result?: string
    oldrevid?: number
    newrevid?: number
    nochange?: boolean
    captcha?: object
    code?: string
    info?: string
  }
}

function refused({ code, message, partial }: WikiError): Saved {
  return { kind: 'refused', code, message, ...(partial && { partial }) }
}

export interface SaveOptions {
  /** The account that the save is to be made as: the wiki refuses it from another one. */
  account?: string
  /** A change tag to mark the edit with. */
  tag?: string
  /** Asked right before anything is sent: where it says no, `save` rejects with Withdrawn. */
  still?: () => boolean
}

/** The edit was not wanted any more, and was not sent. */
export class Withdrawn extends Error {}

/** What the wiki says of an edit where the page is not the one read any more. */
const outdated = new Set(['editconflict', 'nosuchpageid', 'missingtitle', 'pagedeleted'])

/** The wiki failed within the edit, before it was made or after. */
const failedWithin = (error: unknown): boolean =>
  error instanceof WikiError && /^(internal_api_error|unknownerror)/.test(error.code)

/** Refusals of the tag alone, made before anything is saved. */
const tagRefused = (error: unknown): boolean =>
  error instanceof WikiError && /^(badtags|tags-apply-)/.test(error.code)

/**
 * Saves the text of a page over the revision it was made from, as one edit. The page is named by its
 * number: under its title there may be another by the time the edit arrives. Rejects with
 * UnknownOutcome when no answer told how the edit ended; it is not sent again. An edit that the
 * wiki refuses for its tag is sent once more without it, which the answer tells as `untagged`.
 */
export async function save(
  api: WikiApi,
  base: Revision,
  text: string,
  summary: string,
  { account, tag, still = () => true }: SaveOptions = {}
): Promise<Saved> {
  if (!(await isNewest(api, base))) return { kind: 'stale' }
  if (text === base.text) return { kind: 'unchanged' }
  const params: Params = {
    action: 'edit',
    pageid: base.page,
    text,
    summary,
    baserevid: base.id,
    nocreate: true,
    assert: 'user',
    ...(account !== undefined && { assertuser: account })
  }
  const send = (all: Params): Promise<Edited> => {
    if (!still()) throw new Withdrawn('withdrawn')
    return api.edit(all)
  }
  let answer: Edited
  let untagged = false
  try {
    try {
      answer = await send(tag === undefined ? params : { ...params, tags: tag })
    } catch (error) {
      if (tag === undefined || !tagRefused(error)) throw error
      untagged = true
      answer = await send(params)
    }
  } catch (error) {
    if (error instanceof Withdrawn) throw error
    if (error instanceof WikiError && !failedWithin(error)) {
      return outdated.has(error.code) ? { kind: 'stale' } : refused(error)
    }
    const why = error instanceof Error ? error.message : String(error)
    throw new UnknownOutcome(why, error)
  }
  const { result, oldrevid, newrevid, nochange, captcha, code, info = '' } = answer.edit ?? {}
  if (result === 'Failure') {
    const refusal = captcha ? 'captcha' : (code ?? 'failure')
    return { kind: 'refused', code: refusal, message: plainText(info) }
  }
  if (result !== 'Success') throw new UnknownOutcome('the answer does not tell how the edit ended')
  if (nochange) return { kind: 'unchanged' }
  return {
    kind: 'saved',
    revision: newrevid!,
    ...(oldrevid !== undefined && oldrevid !== base.id && { over: oldrevid }),
    ...(untagged && { untagged: true as const })
  }
}
