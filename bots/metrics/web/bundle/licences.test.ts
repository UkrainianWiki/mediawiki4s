import { expect, it } from 'vitest'

import { licencesOf, type Folders } from './licences'

/** The files of the installed packages, by their paths. */
function installed(files: Record<string, string>): Folders {
  return {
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
  return JSON.stringify({ name, version: '1.0.0', license: 'MIT', ...more })
}

const at = '/web/node_modules'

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
      '\0virtual:helper',
      `${at}/two/dist/a.js`,
      `${at}/two/dist/b.js?query`,
      `\0${at}/@example/one/index.js`
    ],
    folders
  )
  const packages = text.split('\n\n\n').slice(1)
  expect(packages).toEqual([
    '@example/one 1.0.0, MIT\n-----------------------\n\nThe text of one\nand more\n\nA notice',
    'two 1.0.0, ISC\n--------------\n\nThe text of two\n'
  ])
})

it('A package without a file of its licence is named with the licence\'s id', async () => {
  const folders = installed({ [`${at}/bare/package.json`]: described('bare') })
  const text = await licencesOf([`${at}/bare/index.js`], folders)
  expect(text).toMatch(/\n\n\nbare 1\.0\.0, MIT\n-+\n\nThe package has no file with the text/)
})

it('A package that tells no licence at all fails the build', async () => {
  const folders = installed({ [`${at}/bare/package.json`]: described('bare', { license: undefined }) })
  await expect(licencesOf([`${at}/bare/index.js`], folders)).rejects.toThrow('bare tells no licence')
})

it('What Codex has built into its own file is named too, what other packages need is not', async () => {
  const folders = installed({
    [`${at}/@wikimedia/codex/package.json`]: described('@wikimedia/codex', {
      dependencies: { floats: '1' }
    }),
    [`${at}/floats/package.json`]: described('floats', { dependencies: { core: '1' } }),
    [`${at}/floats/node_modules/core/package.json`]: described('core', { version: '2.0.0' }),
    [`${at}/core/package.json`]: described('core'),
    [`${at}/vue/package.json`]: described('vue', { dependencies: { compiler: '1' } }),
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
