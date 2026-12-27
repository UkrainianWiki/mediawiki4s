import { describe, expect, test } from 'vitest'

import { sizeColumns } from './columns.ts'
import { columnsOf } from '../fields.ts'
import { config } from './testing.ts'

const columns = columnsOf(config, 'en', false)
const rows = (...values: Record<string, string>[]) =>
  values.map(one => ({ values: new Map(Object.entries(one)) }))
const long = 'A long name of a thing that many words are needed to tell of'

const sized = (room: number, noted: string[] = []) => {
  const widths = sizeColumns(columns, rows({ ID: '01-001', name: long, type: 'A' }), new Set(noted), room)
  return Object.fromEntries(columns.map((column, i) => [column.field.name, widths[i]!]))
}

describe('the widths of the columns', () => {
  test('of short values are what those and the heading need', () => {
    const { ID, type, gone } = sized(80)
    expect(ID).toBeLessThan(5)
    expect(type).toBeLessThan(4)
    expect(gone).toBeLessThan(6)
    expect(sized(200).ID).toBe(ID)
  })

  test('of long text are the rest of the room, down to a least', () => {
    const widths = sized(30)
    expect(Object.values(widths).reduce((sum, width) => sum + width, 0)).toBeCloseTo(30)
    expect(sized(5).name).toBeGreaterThanOrEqual(7)
  })

  test('make room for a warning where there is one', () => {
    expect(sized(80, ['ID']).ID).toBeGreaterThanOrEqual(6.5)
  })
})
