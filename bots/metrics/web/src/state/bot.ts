import { inject, readonly, ref, type InjectionKey, type Ref } from 'vue'

import { ApiFailure } from '../api/client'

/**
 * What came of a request: the answer, or why the bot did not do it, in its own words. It has
 * neither when no bot answered.
 */
export interface Asked<A> {
  answer?: A
  why?: string
  /** The status of the answer with which it was refused. */
  status?: number
}

export interface Bot {
  /** Whether no bot answered the last request. */
  gone: Readonly<Ref<boolean>>
  ask<A>(request: () => Promise<A>): Promise<Asked<A>>
}

/** The bot as all that the page has asks it, so that the page says once when it is gone. */
export function newBot(): Bot {
  const gone = ref(false)

  async function ask<A>(request: () => Promise<A>): Promise<Asked<A>> {
    try {
      const answer = await request()
      gone.value = false
      return { answer }
    } catch (error) {
      if (!(error instanceof ApiFailure)) throw error
      gone.value = error.kind === 'gone'
      return gone.value ? {} : { why: error.message, status: error.status }
    }
  }

  return { gone: readonly(gone), ask }
}

export const botKey: InjectionKey<Bot> = Symbol('bot')

/** What `App.vue` provides under `key` to the screens. */
export function provided<S>(key: InjectionKey<S>): S {
  const state = inject(key)
  if (!state) throw new Error(`nothing is provided for ${String(key)}`)
  return state
}

/** Does what it is given one after another, so that no answer comes after that to a later request. */
export function inTurn(): <A>(act: () => Promise<A>) => Promise<A> {
  let last: Promise<unknown> = Promise.resolve()
  return (act) => {
    const mine = last.then(act, act)
    last = mine
    return mine
  }
}
