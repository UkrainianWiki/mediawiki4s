import type { Plugin } from 'vite'

/** The folders of the installed packages. */
export interface Folders {
  /** The names of what is in a folder. */
  names(folder: string): Promise<string[]>
  /** The text of a file; it fails when there is none. */
  text(path: string): Promise<string>
}

/** What `package.json` of a package tells. */
interface Described {
  name: string
  version: string
  license?: string
  dependencies?: Record<string, string>
}

const packages = '/node_modules/'

/**
 * The packages whose own files hold the code of their dependencies, so that no module of the bundle
 * shows it. The rest of the packages import theirs.
 */
const holdTheirDependencies = ['@wikimedia/codex']

const licenceFile = /^(licen[cs]e|copying|notice)(\.|-|$)/i

const heading =
  'This page is a part of mediawiki4s, GPL-3.0-or-later\n' +
  '(https://github.com/UkrainianWiki/mediawiki4s).\n' +
  'It holds the packages below, each under the licence that is given with it.'

/** Writes `licences.txt` beside the page: the licence of every package whose code is in it. */
export function licences(): Plugin {
  return {
    name: 'licences',
    apply: 'build',
    async generateBundle(_, bundle) {
      const modules = Object.values(bundle).flatMap((file) =>
        file.type === 'chunk' ? file.moduleIds : []
      )
      const source = await licencesOf(modules, {
        names: (folder) => this.fs.readdir(folder),
        text: (path) => this.fs.readFile(path, { encoding: 'utf8' })
      })
      this.emitFile({ type: 'asset', fileName: 'licences.txt', source })
    }
  }
}

/** The licences of the packages that `modules`, the ids of a bundle's modules, come from. */
export async function licencesOf(modules: string[], folders: Folders): Promise<string> {
  const found = new Map<string, Described>()

  async function add(folder: string): Promise<void> {
    if (found.has(folder)) return
    const described = JSON.parse(await folders.text(`${folder}/package.json`)) as Described
    found.set(folder, described)
    if (holdTheirDependencies.includes(described.name)) await addDependencies(folder, described)
  }

  /** Adds all that a package needs, and all that this needs. */
  async function addDependencies(folder: string, { dependencies }: Described): Promise<void> {
    for (const name of Object.keys(dependencies ?? {})) {
      const inner = await folderOf(name, folder, folders)
      if (found.has(inner)) continue
      await add(inner)
      await addDependencies(inner, found.get(inner)!)
    }
  }

  for (const id of modules) {
    const folder = packageFolder(id)
    if (folder !== undefined) await add(folder)
  }
  const texts = await Promise.all(
    [...found]
      .map(([folder, described]) => ({ folder, described }))
      .sort((one, other) => (one.described.name < other.described.name ? -1 : 1))
      .map(({ folder, described }) => licenceOf(folder, described, folders))
  )
  return [heading, ...texts].join('\n\n\n') + '\n'
}

/** The folder of the package that has the module `id`; none for one of the page itself. */
function packageFolder(id: string): string | undefined {
  const path = id.replace('\0', '').replaceAll('\\', '/')
  const start = path.lastIndexOf(packages)
  if (start < 0) return undefined
  const within = path.slice(start + packages.length).split('/')
  const name = within.slice(0, within[0]?.startsWith('@') ? 2 : 1).join('/')
  return path.slice(0, start) + packages + name
}

/** The folder of the package `name` that the one in `folder` gets: its own, else the shared one. */
async function folderOf(name: string, folder: string, folders: Folders): Promise<string> {
  const own = folder + packages + name
  const shared = folder.slice(0, folder.indexOf(packages)) + packages + name
  return folders.text(`${own}/package.json`).then(
    () => own,
    () => shared
  )
}

async function licenceOf(folder: string, described: Described, folders: Folders): Promise<string> {
  const { name, version, license } = described
  if (!license) throw new Error(`the package ${name} tells no licence`)
  // In the order of the letters, whatever their case: the licence before a notice.
  const files = (await folders.names(folder))
    .filter((file) => licenceFile.test(file))
    .sort((one, other) => (one.toLowerCase() < other.toLowerCase() ? -1 : 1))
  const texts = await Promise.all(files.map((file) => folders.text(`${folder}/${file}`)))
  const title = `${name} ${version}, ${license}`
  const text = texts.length
    ? texts.map((one) => one.replaceAll('\r\n', '\n').trimEnd()).join('\n\n')
    : 'The package has no file with the text of its licence.'
  return `${title}\n${'-'.repeat(title.length)}\n\n${text}`
}
