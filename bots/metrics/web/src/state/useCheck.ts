import { readonly, ref, shallowRef, type Ref } from 'vue'

import { check, getDocument } from '../api/client'
import type { DocumentView, ProblemRole, ProblemView, Role } from '../api/types'
import { botKey, provided } from './bot'

/** What the check of a year found, with the tables that its problems are shown in. */
export interface Checked {
  year: number
  problems: ProblemView[]
  keptAside: boolean
  /** The tables that have a problem in a row, but those that cannot be read. */
  tables: Partial<Record<ProblemRole, DocumentView>>
}

export interface Check {
  /** What the last check of this year found; none before its end and when it was refused. */
  checked: Readonly<Ref<Checked | undefined>>
  /** Why the last check was refused. */
  refused: Readonly<Ref<string | undefined>>
  again(): Promise<void>
}

const tableRoles: readonly ProblemRole[] = [
  'register',
  'programmes',
  'directions',
  'targets',
  'rules'
] satisfies Role[]

/** The check of the files for `year`. When a newer one was begun, the end of an older is dropped. */
export function useCheck(year: Readonly<Ref<number | undefined>>): Check {
  const { ask } = provided(botKey)
  const checked = shallowRef<Checked>()
  const refused = ref<string>()
  let latest = 0

  async function again(): Promise<void> {
    const mine = ++latest
    const of = year.value
    if (checked.value?.year !== of) checked.value = undefined
    if (of === undefined) {
      refused.value = undefined
      return
    }
    const { answer, why } = await ask(() => check(of))
    const answered = answer !== undefined || why !== undefined
    if (mine !== latest || !answered) return
    const tables = answer ? await tablesOf(answer.problems) : {}
    if (mine !== latest) return
    refused.value = why
    checked.value = answer && { ...answer, year: of, tables }
  }

  async function tablesOf(problems: ProblemView[]): Promise<Checked['tables']> {
    const inRows = problems.filter((problem) => problem.line !== null).map(({ role }) => role)
    const roles = tableRoles.filter((role) => inRows.includes(role)) as Role[]
    const found = await Promise.all(
      roles.map(async (role) => [role, (await ask(() => getDocument(role))).answer] as const)
    )
    return Object.fromEntries(found)
  }

  return { checked, refused: readonly(refused), again }
}
