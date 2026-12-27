// The comment at the head of a built file: whose it is, and the licences of what it holds.
import { readFileSync } from 'node:fs'

const packages = '/node_modules/'
const modules = new URL('../../node_modules/', import.meta.url)

/** The packages that make modules that lie in no file, by how the modules' ids begin. */
const madeBy: [string, string][] = [
  ['\0plugin-vue:export-helper', '@vitejs/plugin-vue'],
  // The bundler's own, and what it writes for an older edition of the language.
  ['\0rolldown/', 'rolldown'],
  ['\0@oxc-project+runtime', 'rolldown']
]

function packageOf(id: string): string | undefined {
  const at = id.lastIndexOf(packages)
  if (at >= 0) {
    const within = id.slice(at + packages.length).split('/')
    return within.slice(0, within[0]!.startsWith('@') ? 2 : 1).join('/')
  }
  if (!id.startsWith('\0')) return undefined
  const maker = madeBy.find(([start]) => id.startsWith(start))?.[1]
  if (!maker) throw new Error(`no package is known for the module ${id.slice(1)}: name it in madeBy`)
  return maker
}

function licenceOf(name: string): string {
  const read = (file: string): string => readFileSync(new URL(`${name}/${file}`, modules), 'utf8')
  const { version, license } = JSON.parse(read('package.json')) as Record<string, string>
  return `${name} ${version}, ${license}\n\n${read('LICENSE').trim()}`
}

/** `ids` are the modules that the file is made of. */
export function headOf(ids: string[]): string {
  const held = [...new Set(ids.flatMap(id => packageOf(id) ?? []))].sort()
  const own = [
    'The editor of monument lists, a part of mediawiki4s:',
    'https://github.com/UkrainianWiki/mediawiki4s (apps/monument-lists). GPL-3.0-or-later.',
    'This file is built: change its sources there.'
  ].join('\n')
  const parts = held.length ? [own, 'It holds these packages:', ...held.map(licenceOf)] : [own]
  return parts.join('\n\n').replaceAll('*/', '* /')
}
