// @vitest-environment node
import { describe, expect, test } from 'vitest'

import { configFor, layoutOf, listConfig, rowRules, type ListConfig } from './lists.ts'
import nl from './sources/nl_nl.json' with { type: 'json' }

const fieldOf = (config: ListConfig, name: string) => config.fields.find(f => f.name === name)

const source = {
  country: 'xx',
  lang: 'en',
  project: 'wikipedia',
  rowTemplate: 'Row',
  primkey: 'id',
  fields: [
    { source: 'No', dest: 'id' },
    { source: 'title', dest: 'name' },
    { source: 'folder', dest: 'commonscat' },
    { source: 'folder', dest: 'gallery' },
    { source: 'title', dest: 'article' },
    { source: '', dest: '' },
    { source: 'note' }
  ]
}

describe('a source alone', () => {
  const config = listConfig(nl)

  test('gives the wiki, the templates and the id', () => {
    expect(config).toMatchObject({
      id: 'nl_nl',
      wiki: 'nl.wikipedia.org',
      namespaces: [0],
      templates: {
        row: ['Tabelrij rijksmonument'],
        header: ['Tabelkop rijksmonumenten'],
        prefixes: ['Template']
      },
      idFields: ['objrijksnr']
    })
  })

  test('gives each field a kind by where it goes, and its name as label', () => {
    const other = config.fields.filter(f => f.kind !== 'text')
    const kinds = Object.fromEntries(other.map(f => [f.name, f.kind]))
    expect(kinds).toEqual({
      objrijksnr: 'id',
      lat: 'lat',
      lon: 'lon',
      image: 'photo',
      commonscat: 'commonscat',
      wd_item: 'wikidata'
    })
    for (const { name, label } of config.fields) expect(label).toEqual({ nl: name })
  })

  test('keeps the order of the source, each field once', () => {
    expect(listConfig(source).fields.map(f => [f.name, f.kind])).toEqual([
      ['No', 'id'],
      ['title', 'text'],
      ['folder', 'commonscat'],
      ['note', 'text']
    ])
    expect(listConfig(source).order).toEqual(['No', 'title', 'folder', 'note'])
    expect(config.order).toEqual(config.fields.map(f => f.name))
  })

  test('takes an id of several fields, told by where they go', () => {
    const several = {
      ...source,
      primkey: ['region', 'id'],
      fields: [
        { source: 'area', dest: 'region' },
        { source: 'No', dest: 'id' }
      ]
    }
    expect(listConfig(several).idFields).toEqual(['area', 'No'])
    expect(listConfig(several).fields.map(f => f.kind)).toEqual(['text', 'id'])
  })

  test('takes a source without a header, fields or namespaces', () => {
    const bare = { country: 'xx', lang: 'commons', project: 'commons', rowTemplate: 'Row' }
    expect(listConfig(bare)).toMatchObject({
      wiki: 'commons.wikimedia.org',
      namespaces: [0],
      templates: { header: [] },
      idFields: [],
      fields: []
    })
  })

  test('is refused without a row template', () => {
    expect(() => listConfig({ ...source, rowTemplate: undefined })).toThrow('xx_en has no rowTemplate')
  })

  test('is refused when a part of its id goes nowhere', () => {
    expect(() => listConfig({ ...source, primkey: 'number' })).toThrow('number')
  })
})

describe('a source with more', () => {
  test('changes its fields, adds others and orders them', () => {
    const config = listConfig(source, {
      prefixes: ['Vorlage'],
      fields: { title: { label: { en: 'Title' }, kind: 'place' } },
      added: { extra: { kind: 'flag' } },
      order: ['extra', 'title'],
      idPrefixLength: 3
    })
    expect(fieldOf(config, 'title')).toEqual({ name: 'title', label: { en: 'Title' }, kind: 'place' })
    expect(fieldOf(config, 'extra')).toEqual({ name: 'extra', label: { en: 'extra' }, kind: 'flag' })
    expect(config.order).toEqual(['extra', 'title'])
    expect(config.templates.prefixes).toEqual(['Vorlage'])
    expect(config.idPrefixLength).toBe(3)
  })

  test('names the fields it does not know', () => {
    expect(() => listConfig(source, { fields: { ttle: {}, nte: {} } })).toThrow('ttle, nte')
    expect(() => listConfig(source, { order: ['title', 'plce'] })).toThrow('plce')
    expect(() => listConfig(source, { added: { title: {} } })).toThrow('title')
  })

  test('takes the field of the parts of a complex, and names one it does not know', () => {
    expect(listConfig(source, { complexField: 'note' }).complexField).toBe('note')
    expect(() => listConfig(source, { complexField: 'nte' })).toThrow('nte')
  })

  test('takes the field of a monument’s name, and names one it does not know', () => {
    expect(listConfig(source, { nameField: 'note' }).nameField).toBe('note')
    expect(() => listConfig(source, { nameField: 'nte' })).toThrow('nte')
  })

  test('names a choice given twice', () => {
    const choice = (value: string) => ({ value, label: { en: value } })
    const more = { fields: { note: { choices: [choice('a'), choice('b'), choice('a')] } } }
    expect(() => listConfig(source, more)).toThrow('note: a')
  })

  test('names a kind it does not know', () => {
    const more = { fields: { note: { kind: 'date' as never } } }
    expect(() => listConfig(source, more)).toThrow('note is of an unknown kind, date')
  })
})

describe('the configuration of a page', () => {
  const wlm = configFor('uk.wikipedia.org', ['ВЛП-рядок'])!
  const wle = configFor('uk.wikipedia.org', ['ВЛЗ-рядок'])!

  test('is found by its row template, as MediaWiki reads a name', () => {
    expect(wlm.id).toBe('ua_uk')
    expect(wle.id).toBe('ua-wle_uk')
    expect(configFor('uk.wikipedia.org', ['reflist', 'Шаблон:вЛП-рядок'])).toBe(wlm)
    expect(configFor('nl.wikipedia.org', ['tabelrij_rijksmonument'])?.id).toBe('nl_nl')
    expect(configFor('nl.wikipedia.org', ['Sjabloon:Tabelrij rijksmonument'])?.id).toBe('nl_nl')
  })

  test('is none for another template or another wiki', () => {
    expect(configFor('uk.wikipedia.org', ['reflist'])).toBeUndefined()
    expect(configFor('nl.wikipedia.org', ['ВЛП-рядок'])).toBeUndefined()
  })

  test('tells how rows are written', () => {
    expect(layoutOf(wlm)).toEqual({ rowTemplate: 'ВЛП-рядок', order: wlm.order })
  })

  const kindsOf = (config: ListConfig, names: string[]) => names.map(name => fieldOf(config, name)?.kind)
  const valuesOf = (config: ListConfig, name: string) =>
    fieldOf(config, name)?.choices?.map(c => c.value)

  test('of the monuments of Ukraine', () => {
    expect(wlm).toMatchObject({
      namespaces: [4],
      templates: {
        row: ['ВЛП-рядок', 'WLM-рядок'],
        header: ['WLM-шапка'],
        prefixes: ['Шаблон', 'Template']
      },
      idFields: ['ID'],
      idPattern: '^\\d\\d-\\d{3}-\\d{4}$',
      idPrefixLength: 6,
      idSeparator: '-',
      commonsTrackerCategory: 'Cultural heritage monuments in Ukraine with known IDs',
      wikidataPrefix: 'UA-',
      bounds: [44.0, 22.0, 52.5, 40.3],
      references: [{ template: 'нмку2', titlesFrom: 'Шаблон:Нмку' }]
    })
    expect(wlm.order.join(', ')).toBe(
      'ID, wikidata, назва, назва-уточн, рік, комплекс, нас_пункт, тип-нп, адреса, сорт-адреса, ' +
        'широта, довгота, охоронний номер, тип, ref-type, галерея, фото, бали'
    )
    expect(kindsOf(wlm, ['виключений', 'бали', 'нас_пункт', 'wikidata'])).toEqual([
      'flag',
      'hidden',
      'place',
      'wikidata'
    ])
    const references = ['ref-type', 'ref-name', 'ref-number', 'ref-address', 'ref-place', 'ref-year']
    expect(kindsOf(wlm, references)).toEqual(references.map(() => 'reference'))
    expect(valuesOf(wlm, 'тип-нп')).toEqual(['С', 'М', 'Т', 'Щ'])
    expect(valuesOf(wlm, 'комплекс')).toEqual(['1', 'begin', '2', 'end', 'begin3', '3', 'begin4', '4'])
    const types = 'А І М Х НТ СП Л МБ'
      .split(' ')
      .flatMap(kind => ['нац', 'місц', 'щв'].map(degree => `${kind}-${degree}`))
    expect(valuesOf(wlm, 'тип')).toEqual(types)
    expect(fieldOf(wlm, 'тип')?.several).toBe(', ')
  })

  test('of the nature sites of Ukraine', () => {
    expect(wle).toMatchObject({
      wiki: 'uk.wikipedia.org',
      namespaces: [4],
      templates: { row: ['ВЛЗ-рядок'], header: ['ВЛЗ-шапка'], prefixes: ['Шаблон', 'Template'] },
      idFields: ['ID'],
      idPattern: wlm.idPattern,
      idPrefixLength: 6,
      idSeparator: '-',
      commonsTrackerCategory: 'Natural heritage sites in Ukraine with known IDs',
      bounds: wlm.bounds
    })
    expect(wle.wikidataPrefix).toBeUndefined()
    expect(wle.order.join(', ')).toBe(
      'ID, wikidata, назва, постанова, розташування, користувач, площа, широта, довгота, тип, ' +
        'підтип, фото, галерея'
    )
    const names = ['ID', 'широта', 'довгота', 'фото', 'галерея', 'wikidata', 'скасовано']
    const kinds = ['id', 'lat', 'lon', 'photo', 'commonscat', 'wikidata', 'flag']
    expect(kindsOf(wle, names)).toEqual(kinds)
  })

  test('has the series of the running numbers of an id', () => {
    expect(wlm.idSeries).toEqual([
      { from: 1, to: 4999, label: { uk: 'звичайні', en: 'ordinary' } },
      {
        from: 9001,
        to: 9999,
        label: { uk: 'комплекси й додані редакторами', en: 'complexes and added by editors' }
      }
    ])
    expect(wle.idSeries).toEqual([{ from: 5001, to: 8999, label: { uk: 'звичайні', en: 'ordinary' } }])
  })

  test('makes a number of the register number only', () => {
    expect(fieldOf(wlm, 'охоронний номер')?.kind).toBe('number')
    // Areas have decimal commas and words.
    expect(fieldOf(wle, 'площа')?.kind).toBe('text')
  })

  test('says what the choices of a type and of a complex mean', () => {
    const labelOf = (name: string, value: string) =>
      fieldOf(wlm, name)?.choices?.find(c => c.value === value)?.label
    expect(labelOf('тип', 'А-нац')).toEqual({
      uk: 'архітектура, національного значення',
      en: 'architecture, national importance'
    })
    expect(labelOf('тип', 'Х-щв')).toEqual({
      uk: 'археологія, щойно виявлений',
      en: 'archaeology, newly discovered'
    })
    expect(labelOf('комплекс', '1')).toEqual({ uk: 'сам комплекс', en: 'the complex itself' })
    expect(labelOf('комплекс', 'end')).toEqual({ uk: 'остання частина', en: 'last part' })
  })

  test('has labels in its languages for every field and choice', () => {
    const shipped: [ListConfig, string[]][] = [
      [wlm, ['uk', 'en']],
      [wle, ['uk', 'en']],
      [configFor('nl.wikipedia.org', ['Tabelrij rijksmonument'])!, ['nl', 'en']]
    ]
    for (const [config, languages] of shipped) {
      const labelled = config.fields.flatMap(f => [f, ...(f.choices ?? [])])
      for (const { label } of labelled) {
        expect(Object.keys(label).sort(), JSON.stringify(label)).toEqual([...languages].sort())
        for (const text of Object.values(label)) expect(text).not.toBe('')
      }
    }
  })
})

test('the rules that reapply tells rows by', () => {
  const fields = (['text', 'place', 'choice', 'flag', 'reference', 'hidden', 'photo'] as const).map(
    kind => ({ name: `${kind} field`, label: {}, kind })
  )
  expect(rowRules({ fields, idFields: ['id'], idPattern: '^x$' })).toEqual({
    idFields: ['id'],
    idPattern: '^x$',
    commonFields: ['place', 'choice', 'flag', 'reference', 'hidden'].map(kind => `${kind} field`)
  })
})

test('what a wiki calls its files is told by its own file', () => {
  expect(configFor('uk.wikipedia.org', ['ВЛП-рядок'])!.filePrefixes).toContain('Файл')
  expect(listConfig(nl).filePrefixes).toBeUndefined()
})

test('the language of a wiki’s own text is the source’s', () => {
  expect(listConfig(nl).lang).toBe('nl')
})

describe('the columns shown first', () => {
  test('are those the country names, in its order', () => {
    expect(listConfig(source, { columns: ['note', 'No'] }).columns).toEqual(['note', 'No'])
    expect(listConfig(source).columns).toBeUndefined()
  })

  test.each([
    [['No', 'nothing'], 'unknown columns: nothing'],
    [['No', 'No'], 'columns given twice: No']
  ])('are refused when %s', (columns, message) => {
    expect(() => listConfig(source, { columns })).toThrow(message)
  })

  test('of the Ukrainian lists begin with the id and end with the Wikidata item', () => {
    for (const template of ['ВЛП-рядок', 'ВЛЗ-рядок']) {
      const found = configFor('uk.wikipedia.org', [template])!
      expect(found, template).toBeDefined()
      expect(found.columns?.[0]).toBe(found.idFields[0])
      expect(fieldOf(found, found.columns!.at(-1)!)?.kind).toBe('wikidata')
    }
  })
})

test('the Ukrainian lists show the gallery right after the photo', () => {
  for (const [wiki, row] of [
    ['uk.wikipedia.org', 'ВЛП-рядок'],
    ['uk.wikipedia.org', 'ВЛЗ-рядок']
  ] as const) {
    const { columns } = configFor(wiki, [row])!
    expect(columns![columns!.indexOf('фото') + 1], row).toBe('галерея')
  }
})

describe('the photos of a list', () => {
  test('of Ukraine hold the id in these templates', () => {
    const [built, natural] = ['ВЛП-рядок', 'ВЛЗ-рядок'].map(row => configFor('uk.wikipedia.org', [row])!)
    expect(built!.photoTemplates).toEqual(['Monument Ukraine', "Пам'ятка України"])
    expect(natural!.photoTemplates).toEqual(['UkrainianNaturalHeritageSite'])
    expect(natural!.areaField).toBe('площа')
  })

  test('are refused an area in a field that is not there', () => {
    expect(() => listConfig(source, { areaField: 'nothing' })).toThrow('unknown area field: nothing')
  })
})

describe('the settings of a save', () => {
  test.each(['tag', '#two words', '#'])('refuse %s as a hashtag', summaryTag => {
    expect(() => listConfig(source, { summaryTag })).toThrow('summaryTag')
  })

  test.each(['', 'a|b'])('refuse “%s” as a change tag', changeTag => {
    expect(() => listConfig(source, { changeTag })).toThrow('changeTag')
  })

  test('the lists of Ukraine have the hashtag', () => {
    for (const template of ['ВЛП-рядок', 'ВЛЗ-рядок']) {
      const config = configFor('uk.wikipedia.org', [template])
      if (config) expect(config.summaryTag).toBe('#monumentlists')
    }
    expect(configFor('uk.wikipedia.org', ['ВЛП-рядок'])!.summaryTag).toBe('#monumentlists')
  })
})
