import type { InjectionKey, Ref } from 'vue'

import type { ActivityWord } from '../api/client'
import type { RunActivity } from '../api/types'

/** What the rows of a count's activities can say of them. */
export interface RowControl {
  /** Whether the count takes it now. */
  isOn: Readonly<Ref<boolean>>
  /** Says it, after a question when something that was read is lost by it. */
  tell(word: ActivityWord, activity: RunActivity): void
}

export const controlKey: InjectionKey<RowControl> = Symbol('control')
