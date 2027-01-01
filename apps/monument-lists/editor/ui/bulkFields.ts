// The fields that one action may write in many rows.
import type { ListConfig } from '../../config/lists.ts'
import { columnsOf, type Column } from '../fields.ts'

/** Every field with an input but those of the id, which tells the rows apart. */
export const bulkColumns = (config: ListConfig, language: string): Column[] =>
  columnsOf(config, language, true).filter(
    column => !column.id && column.field.kind !== 'id'
  )
