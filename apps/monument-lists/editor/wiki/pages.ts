// Reading the revisions of a page and saving it.
import { plainText, WikiError, type Params, type WikiApi } from './api.ts'

export interface Revision {
  title: string
  id: number
  text: string
}

export type Saved =
  | { kind: 'saved'; revision: number }
  | { kind: 'unchanged' }
  | { kind: 'stale' }
  | { kind: 'refused'; code: string; message: string }

/** The most revisions between two that are fetched. */
const mostBetween = 50

const content = { prop: 'revisions', rvprop: 'ids|content', rvslots: 'main' }

interface Answered {
  revid: number
  /** Without content when the text is hidden from the reader. */
  slots?: { main: { content?: string } }
}

interface PageAnswer {
  query: {
    pages?: { title: string; missing?: boolean; revisions?: Answered[] }[]
    badrevids?: object
  }
  continue?: Params
}

function pageOf(answer: PageAnswer): { title: string; revisions: Answered[] } {
  if (answer.query.badrevids) throw new WikiError('nosuchrevid', 'no such revision')
  const page = answer.query.pages![0]!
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
 * The revisions of a page after one and before another, oldest first; null when they are more than
 * 50. Those whose text is hidden are left out.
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
  return ids.flatMap(id => {
    const text = texts.get(id)
    return text === undefined ? [] : [{ title, id, text }]
  })
}

interface Edited {
  edit?: {
    result?: string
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

/**
 * Saves the text of a page over the revision it was made from, as one edit. Rejects when no answer
 * came; then the edit may have been saved or not, and it is not sent again.
 */
export async function save(
  api: WikiApi,
  base: Revision,
  text: string,
  summary: string
): Promise<Saved> {
  try {
    if ((await latestRevision(api, base.title)) !== base.id) return { kind: 'stale' }
  } catch (error) {
    if (error instanceof WikiError && error.code === 'missingtitle') return refused(error)
    throw error
  }
  if (text === base.text) return { kind: 'unchanged' }
  let answer: Edited
  try {
    answer = await api.edit({
      action: 'edit',
      title: base.title,
      text,
      summary,
      baserevid: base.id,
      nocreate: true,
      assert: 'user'
    })
  } catch (error) {
    if (error instanceof WikiError) {
      return error.code === 'editconflict' ? { kind: 'stale' } : refused(error)
    }
    const why = error instanceof Error ? error.message : String(error)
    throw new Error(`the outcome of the save is unknown: ${why}`, { cause: error })
  }
  const { result, newrevid, nochange, captcha, code, info = '' } = answer.edit ?? {}
  if (result !== 'Success') {
    const refusal = captcha ? 'captcha' : (code ?? 'failure')
    return { kind: 'refused', code: refusal, message: plainText(info) }
  }
  return nochange ? { kind: 'unchanged' } : { kind: 'saved', revision: newrevid! }
}
