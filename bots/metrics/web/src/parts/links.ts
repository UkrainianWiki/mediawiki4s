import type { Settings } from '../api/types'
import { msg } from '../i18n/messages'

/*
 * The addresses of the settings: that of the grant request, and those of the reports by year. A
 * person types them, or writes them in `project.json`, so each is looked at before it makes a link.
 */

export interface PageLink {
  name: string
  address: string
}

const label = String.raw`[\p{L}\p{N}](?:[\p{L}\p{M}\p{N}\-]*[\p{L}\p{M}\p{N}])?`

/**
 * The form that the bot asks for too (`Links.scala`); the sample `addresses` holds both to it. The page
 * is the stricter of the two: `isAddress` also asks the browser whether it can read the address, which
 * one like `https://256.1.1.1/` cannot be, though the bot saves it.
 */
const addressForm = new RegExp(
  String.raw`^https://${label}(?:\.${label})+(?::\d{1,5})?(?:[/?#][^\p{Z}\p{C}\\"<>]*)?$`,
  'u'
)

/** Whether `text` is the address of a page with https, so that it may make a link. */
export function isAddress(text: string): boolean {
  return addressForm.test(text) && URL.canParse(text) && new URL(text).protocol === 'https:'
}

/** The links to show with the figures of `year`; none for an address that is not one. */
export function linksOf({ links }: Settings, year: number | undefined): PageLink[] {
  const report = year === undefined ? undefined : links.reports[year]
  const found: PageLink[] = []
  if (isAddress(links.grant ?? '')) {
    found.push({ name: msg('link-grant'), address: links.grant! })
  }
  if (year !== undefined && report !== undefined && isAddress(report)) {
    found.push({ name: msg('link-report', year), address: report })
  }
  return found
}

/** A wiki as the register names it, such as `uk.wikipedia`: the first parts of its address. */
const wikiForm = /^[a-z\d]+(?:-[a-z\d]+)*(?:\.[a-z\d]+(?:-[a-z\d]+)*)+$/

/**
 * What `account` did on each of `wikis`, `name` being the wiki. There is no link to one whose name
 * is no part of an address.
 */
export function contributionsOf(account: string, wikis: string[]): PageLink[] {
  // As MediaWiki writes it in an address.
  const page = encodeURIComponent(account.replaceAll(' ', '_'))
  return wikis
    .filter((wiki) => wikiForm.test(wiki))
    .map((wiki) => ({
      name: wiki,
      address: `https://${wiki}.org/wiki/Special:Contributions/${page}`
    }))
}
