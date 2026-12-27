// The text a save would write, given only once it is shown to hold what was meant and nothing else.
import { unmeant, type Meant, type Unmeant } from '../damage.ts'
import { applyChanges, type Change, type Layout } from '../wikitext/change.ts'
import { mendedText, type Mend } from '../wikitext/mend.ts'
import { readPage, type Page } from '../wikitext/page.ts'

export type Written = { text: string } | { refused: Unmeant[] }

/**
 * `read` is the page as the wiki has it, `mended` the same with the mends, which the changes speak
 * of. `apply` is given by a test, to see that a mistake in what makes the text is refused.
 */
export function textToSave(
  read: Page,
  mended: Page,
  mends: Mend[],
  changes: Change[],
  layout: Layout,
  apply = applyChanges
): Written {
  if (mendedText(read.text, mends) !== mended.text) return { refused: [{ what: 'place' }] }
  const text = apply(mended, changes, layout)
  const meant: Meant[] = [...mends.map(mend => ({ ...mend, kind: 'mend' as const })), ...changes]
  const refused = unmeant(read, readPage(text, read.templates), meant)
  return refused.length > 0 ? { refused } : { text }
}
