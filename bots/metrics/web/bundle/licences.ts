import type { Plugin } from 'vite'

/** The installed packages. */
export interface Installed {
  /** The folder `node_modules` of the page. */
  folder: string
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
  repository?: string | { url: string }
  homepage?: string
  dependencies?: Record<string, string>
}

const packages = '/node_modules/'

/**
 * The packages whose own files hold the code of their dependencies, so that no module of the bundle
 * shows it. The rest of the packages import theirs.
 */
const holdTheirDependencies = ['@wikimedia/codex']

/** The packages whose plugins make a module that lies in no file, by the module's id. */
const madeBy: Record<string, string> = {
  '\0plugin-vue:export-helper': '@vitejs/plugin-vue'
}

/** Why a package without a file of its licence may be in the page, by its name. */
const withoutFile: Record<string, string> = {}

const licenceFile = /^(licen[cs]e|copying|notice)(\.|-|$)/i

const heading =
  'This page is a part of mediawiki4s, GPL-3.0-or-later\n' +
  '(https://github.com/UkrainianWiki/mediawiki4s).\n' +
  'It holds the packages below, each under the licence that is given with it.'

/** Writes `licences.txt` beside the page: the licence of every package whose code is in it. */
export function licences(): Plugin {
  let folder: string
  return {
    name: 'licences',
    apply: 'build',
    configResolved(config) {
      folder = `${config.root}/node_modules`
    },
    async generateBundle(_, bundle) {
      const modules = Object.values(bundle).flatMap((file) =>
        file.type === 'chunk' ? file.moduleIds : []
      )
      const source = await licencesOf(modules, {
        folder,
        names: (folder) => this.fs.readdir(folder),
        text: (path) => this.fs.readFile(path, { encoding: 'utf8' })
      })
      this.emitFile({ type: 'asset', fileName: 'licences.txt', source })
    }
  }
}

/**
 * The licences of the packages that `modules`, the ids of a bundle's modules, come from. It fails
 * for a module that is neither the page's nor known to be a package's, and for a package without
 * its licence, unless `excused` says why it has no file of it.
 */
export async function licencesOf(
  modules: string[],
  folders: Installed,
  excused = withoutFile
): Promise<string> {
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
    const folder = packageFolder(id, folders.folder)
    if (folder !== undefined) await add(folder)
  }
  const texts = await Promise.all(
    [...found]
      .map(([folder, described]) => ({ folder, described }))
      .sort((one, other) => (one.described.name < other.described.name ? -1 : 1))
      .map(({ folder, described }) => licenceOf(folder, described, folders, excused))
  )
  return [heading, ...texts].join('\n\n\n') + '\n'
}

/** The folder of the package that has the module `id`; none for one of the page itself. */
function packageFolder(id: string, installed: string): string | undefined {
  const maker = madeBy[id]
  if (maker !== undefined) return `${installed}/${maker}`
  const path = id.replace('\0', '').replaceAll('\\', '/')
  const start = path.lastIndexOf(packages)
  if (start < 0) {
    if (isFile(id)) return undefined
    throw new Error(`no package is known for the module ${id.replace('\0', '')}: name it in madeBy`)
  }
  const within = path.slice(start + packages.length).split('/')
  const name = within.slice(0, within[0]?.startsWith('@') ? 2 : 1).join('/')
  return path.slice(0, start) + packages + name
}

/** Whether a module lies in a file, so that its id is a whole path; a plugin's own has a name. */
function isFile(id: string): boolean {
  return /^(\/|[a-z]:[\\/])/i.test(id)
}

/** The folder of the package `name` that the one in `folder` gets: its own, else the shared one. */
async function folderOf(name: string, folder: string, folders: Installed): Promise<string> {
  const own = folder + packages + name
  const shared = folder.slice(0, folder.indexOf(packages)) + packages + name
  return folders.text(`${own}/package.json`).then(
    () => own,
    () => shared
  )
}

/** Where a package comes from: the page of its repository, else its own. */
function addressOf({ repository, homepage }: Described): string | undefined {
  const given = typeof repository === 'string' ? repository : repository?.url
  const onGitHub = given?.match(/^(?:github:)?([\w.-]+\/[\w.-]+)$/)?.[1]
  if (onGitHub) return `https://github.com/${onGitHub}`
  const page = given
    ?.replace(/^git\+/, '')
    .replace(/^(?:git|ssh):\/\/(?:[^@/]*@)?/, 'https://')
    .replace(/\.git$/, '')
  return page && /^https?:\/\//.test(page) ? page : homepage
}

async function licenceOf(
  folder: string,
  described: Described,
  folders: Installed,
  excused: Record<string, string>
): Promise<string> {
  const { name, version, license } = described
  if (!license) throw new Error(`the package ${name} tells no licence`)
  const address = addressOf(described)
  if (!address) throw new Error(`the package ${name} tells no address`)
  // In the order of the letters, whatever their case: the licence before a notice.
  const files = (await folders.names(folder))
    .filter((file) => licenceFile.test(file))
    .sort((one, other) => (one.toLowerCase() < other.toLowerCase() ? -1 : 1))
  const texts = await Promise.all(files.map((file) => folders.text(`${folder}/${file}`)))
  const why = excused[name]
  if (!texts.length && why === undefined) {
    throw new Error(`the package ${name} has no file with its licence: say why in withoutFile`)
  }
  const title = `${name} ${version}, ${license}`
  const text = texts.length
    ? texts.map((one) => one.replaceAll('\r\n', '\n').trimEnd()).join('\n\n')
    : `The package has no file with its licence: ${why}`
  return `${title}\n${'-'.repeat(title.length)}\n${address}\n\n${text}`
}
