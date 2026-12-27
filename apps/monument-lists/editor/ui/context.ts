// What the inputs need of the editor that holds them, without being handed it through every row.
import { inject, type InjectionKey, type Ref } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import type { RowView } from '../state/useList.ts'
import type { Apis } from '../wiki/lookups.ts'
import type { FileLookups } from './known.ts'

/** The address of a page of the wiki, by its title as people write it. */
export type Address = (page: string, params?: Record<string, string>) => string

export interface EditorContext {
  address: Address
  apis: Apis
  config: ListConfig
  rows: Readonly<Ref<RowView[]>>
  files: FileLookups
}

export const contextKey: InjectionKey<EditorContext> = Symbol('editor')

export function useEditor(): EditorContext {
  return inject(contextKey)!
}
