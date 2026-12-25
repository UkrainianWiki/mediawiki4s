import { expect, it } from 'vitest'

import { licencesOf, type Installed } from './licences'

const at = '/web/node_modules'

/** The files of the installed packages, by their paths. */
function installed(files: Record<string, string>): Installed {
  return {
    folder: at,
    names: async (folder) =>
      Object.keys(files)
        .filter((path) => path.startsWith(`${folder}/`))
        .map((path) => path.slice(folder.length + 1).split('/')[0]!),
    text: async (path) => {
      const text = files[path]
      if (text === undefined) throw new Error(`no file ${path}`)
      return text
    }
  }
}

function described(name: string, more: object = {}): string {
  const homepage = `https://example.org/${name}`
  return JSON.stringify({ name, version: '1.0.0', license: 'MIT', homepage, ...more })
}

it('The licences are those of the packages of the modules, each once and in order', async () => {
  const folders = installed({
    [`${at}/two/package.json`]: described('two', { license: 'ISC' }),
    [`${at}/two/LICENSE.md`]: 'The text of two\n',
    [`${at}/@example/one/package.json`]: described('@example/one'),
    [`${at}/@example/one/licence`]: 'The text of one\r\nand more\r\n',
    [`${at}/@example/one/NOTICE`]: 'A notice',
    [`${at}/unused/package.json`]: described('unused')
  })
  const text = await licencesOf(
    [
      '/web/src/main.ts',
      `${at}/two/dist/a.js`,
      `${at}/two/dist/b.js?query`,
      `\0${at}/@example/one/index.js`
    ],
    folders
  )
  const packages = text.split('\n\n\n').slice(1)
  expect(packages).toEqual([
    '@example/one 1.0.0, MIT\n-----------------------\nhttps://example.org/@example/one\n\n' +
      'The text of one\nand more\n\nA notice',
    'two 1.0.0, ISC\n--------------\nhttps://example.org/two\n\nThe text of two\n'
  ])
})

it('A package without a file of its licence fails the build, unless it is said why', async () => {
  const folders = installed({ [`${at}/bare/package.json`]: described('bare') })
  const modules = [`${at}/bare/index.js`]
  await expect(licencesOf(modules, folders)).rejects.toThrow('bare has no file with its licence')
  const text = await licencesOf(modules, folders, { bare: 'it is made up' })
  expect(text).toMatch(
    /bare 1\.0\.0, MIT\n-+\nhttps:\/\/example\.org\/bare\n\nThe package has no file with its licence: it is made up\n$/
  )
})

it.each([
  ['git+https://example.org/a/b.git', 'https://example.org/a/b'],
  ['git://example.org/a/b.git', 'https://example.org/a/b'],
  ['git+ssh://git@example.org/a/b.git', 'https://example.org/a/b'],
  ['github:a/b', 'https://github.com/a/b'],
  ['a/b', 'https://github.com/a/b'],
  [{ type: 'git', url: 'https://example.org/a/b/' }, 'https://example.org/a/b/'],
  [undefined, 'https://example.org/one']
])('The repository %j is told as the address %s', async (repository, address) => {
  const folders = installed({
    [`${at}/one/package.json`]: described('one', { repository }),
    [`${at}/one/LICENSE`]: 'The text'
  })
  const text = await licencesOf([`${at}/one/index.js`], folders)
  expect(text).toContain(`one 1.0.0, MIT\n--------------\n${address}\n\nThe text`)
})

it('A package that tells no address fails the build', async () => {
  const folders = installed({
    [`${at}/one/package.json`]: described('one', { homepage: undefined }),
    [`${at}/one/LICENSE`]: 'The text'
  })
  await expect(licencesOf([`${at}/one/index.js`], folders)).rejects.toThrow('one tells no address')
})

it('A module that a plugin makes is of its package, and one that nothing knows fails', async () => {
  const folders = installed({
    [`${at}/@vitejs/plugin-vue/package.json`]: described('@vitejs/plugin-vue'),
    [`${at}/@vitejs/plugin-vue/LICENSE`]: 'The text'
  })
  const text = await licencesOf(['\0plugin-vue:export-helper', '/web/src/App.vue?vue'], folders)
  expect(text).toContain('@vitejs/plugin-vue 1.0.0, MIT\n')
  for (const unknown of ['\0virtual:helper', 'virtual:helper']) {
    await expect(licencesOf([unknown], folders)).rejects.toThrow('virtual:helper')
  }
})

it('A package that tells no licence at all fails the build', async () => {
  const folders = installed({ [`${at}/bare/package.json`]: described('bare', { license: undefined }) })
  await expect(licencesOf([`${at}/bare/index.js`], folders)).rejects.toThrow('bare tells no licence')
})

it('What Codex has built into its own file is named too, what other packages need is not', async () => {
  const folders = installed({
    [`${at}/@wikimedia/codex/LICENSE`]: 'The text',
    [`${at}/@wikimedia/codex/package.json`]: described('@wikimedia/codex', {
      dependencies: { floats: '1' }
    }),
    [`${at}/floats/LICENSE`]: 'The text',
    [`${at}/floats/package.json`]: described('floats', { dependencies: { core: '1' } }),
    [`${at}/floats/node_modules/core/LICENSE`]: 'The text',
    [`${at}/floats/node_modules/core/package.json`]: described('core', { version: '2.0.0' }),
    [`${at}/core/LICENSE`]: 'The text',
    [`${at}/core/package.json`]: described('core'),
    [`${at}/vue/LICENSE`]: 'The text',
    [`${at}/vue/package.json`]: described('vue', { dependencies: { compiler: '1' } }),
    [`${at}/compiler/LICENSE`]: 'The text',
    [`${at}/compiler/package.json`]: described('compiler')
  })
  const text = await licencesOf(
    [`${at}/@wikimedia/codex/dist/codex.js`, `${at}/vue/index.js`],
    folders
  )
  expect([...text.matchAll(/^(\S+ \S+), MIT$/gm)].map(([, name]) => name)).toEqual([
    '@wikimedia/codex 1.0.0',
    'core 2.0.0',
    'floats 1.0.0',
    'vue 1.0.0'
  ])
})
