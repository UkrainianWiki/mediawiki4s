// Reading the revisions of a page and saving it.
import { plainText, WikiError, type Params, type WikiApi } from './api.ts'

export interface Revision {
  title: string
  id: number
  text: string
}

/**
 * How a save ended. `over` is there when the page was not edited straight over the revision read:
 * it is the revision that was edited, saved by somebody between the question and the save and
 * merged by the wiki, or the account's own, which the wiki lets it replace without a conflict.
 * Either way the stored text may differ from the one sent, so the page is read again before the
 * next save.
 */
export type Saved =
  | { kind: 'saved'; revision: number; over?: number; untagged?: true }
  | { kind: 'unchanged' }
  | { kind: 'stale' }
  | { kind: 'refused'; code: string; message: string }

/**
 * A save that may have been made or not: the edit was asked for and no answer told how it ended.
 * A failed fetch of the token, before the edit was sent, is reported as this too, since mw.Api
 * does not tell the two apart.
 */
export class UnknownOutcome extends Error {
  constructor(why: string, cause?: unknown) {
    super(`the outcome of the save is unknown: ${why}`, { cause })
    this.name = 'UnknownOutcome'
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
  /** Without content when the text is hidden from the reader. */
  slots?: { main: { content?: string } }
}

interface PageAnswer {
  /** Absent for an empty title. */
  query?: {
    /** Absent for a title of another wiki. */
    pages?: {
      title: string
      missing?: boolean
      invalid?: boolean
      special?: boolean
      revisions?: Answered[]
    }[]
    badrevids?: object
  }
  continue?: Params
}

function pageOf(answer: PageAnswer): { title: string; revisions: Answered[] } {
  if (answer.query?.badrevids) throw new WikiError('nosuchrevid', 'no such revision')
  const page = answer.query?.pages?.[0]
  if (!page || page.invalid) throw new WikiError('invalidtitle', 'not a title of a page')
  if (page.special) throw new WikiError('specialpage', `${page.title} is a special page`)
  if (page.missing) throw new WikiError('missingtitle', `no page ${page.title}`)
  return { title: page.title, revisions: page.revisions ?? [] }
}

/** The newest revision of a page, or the one with the id. */
export async function readRevision(api: WikiApi, title: string, id?: number): Promise<Revision> {
  const which: Params = id === undefined ? { titles: title } : { revids: id }
  const page = pageOf(await api.get({ action: 'query', ...which, ...content }))
  const revision = page.revisions[0]!
  const text = revision.slots?.main.content
  if (text === undefined) throw new WikiError('texthidden', `no text of ${revision.revid}`)
  return { title: page.title, id: revision.revid, text }
}

export async function latestRevision(api: WikiApi, title: string): Promise<number> {
  const asked = { action: 'query', prop: 'revisions', titles: title, rvprop: 'ids' }
  return pageOf(await api.get(asked)).revisions[0]!.revid
}

/**
 * The revisions of a page after one and before another, oldest first. Null when they are more than
 * 50, or when the text of one of them is hidden from the reader: a list with a gap is not given.
 */
export async function revisionsBetween(
  api: WikiApi,
  title: string,
  after: number,
  until: number
): Promise<Revision[] | null> {
  // The ids first, so that nothing is fetched when there are too many.
  const listed: PageAnswer = await api.get({
    action: 'query',
    prop: 'revisions',
    titles: title,
    rvprop: 'ids',
    rvdir: 'newer',
    rvstartid: after,
    rvendid: until,
    // The two ends and one too many.
    rvlimit: mostBetween + 3
  })
  const ids = pageOf(listed)
    .revisions.map(revision => revision.revid)
    .filter(id => id !== after && id !== until)
  if (listed.continue || ids.length > mostBetween) return null
  if (ids.length === 0) return []
  const texts = new Map<number, string>()
  const asked = { action: 'query', revids: ids.join('|'), ...content }
  // Long texts come in several answers.
  let more: Params | undefined = {}
  while (more) {
    const answer: PageAnswer = await api.get({ ...asked, ...more })
    for (const { revid, slots } of pageOf(answer).revisions) {
      const text = slots?.main.content
      if (text !== undefined) texts.set(revid, text)
    }
    more = answer.continue
  }
  if (ids.some(id => !texts.has(id))) return null
  return ids.map(id => ({ title, id, text: texts.get(id)! }))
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

function refused({ code, message }: WikiError): Saved {
  return { kind: 'refused', code, message }
}

export interface SaveOptions {
  /** The account that the save is to be made as: the wiki refuses it from another one. */
  account?: string
  /** A change tag to mark the edit with. */
  tag?: string
}

/** Refusals of the tag alone, made before anything is saved. */
const tagRefused = (error: unknown): boolean =>
  error instanceof WikiError && /^(badtags|tags-apply-)/.test(error.code)

/**
 * Saves the text of a page over the revision it was made from, as one edit. Rejects with
 * UnknownOutcome when no answer told how the edit ended; it is not sent again. An edit that the
 * wiki refuses for its tag is sent once more without it, which the answer tells as `untagged`.
 */
export async function save(
  api: WikiApi,
  base: Revision,
  text: string,
  summary: string,
  { account, tag }: SaveOptions = {}
): Promise<Saved> {
  try {
    if ((await latestRevision(api, base.title)) !== base.id) return { kind: 'stale' }
  } catch (error) {
    if (error instanceof WikiError && error.code === 'missingtitle') return refused(error)
    throw error
  }
  if (text === base.text) return { kind: 'unchanged' }
  const params: Params = {
    action: 'edit',
    title: base.title,
    text,
    summary,
    baserevid: base.id,
    nocreate: true,
    assert: 'user',
    ...(account !== undefined && { assertuser: account })
  }
  let answer: Edited
  let untagged = false
  try {
    try {
      answer = await api.edit(tag === undefined ? params : { ...params, tags: tag })
    } catch (error) {
      if (tag === undefined || !tagRefused(error)) throw error
      untagged = true
      answer = await api.edit(params)
    }
  } catch (error) {
    if (error instanceof WikiError) {
      return error.code === 'editconflict' ? { kind: 'stale' } : refused(error)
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
