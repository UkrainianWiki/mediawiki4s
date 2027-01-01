// A WikiApi for tests: it holds the requests it expects with their answers.
import type { Params, WikiApi } from '../wiki/api.ts'

export interface Expected {
  method: 'get' | 'post' | 'edit'
  params: Params
  answer?: unknown
  /** What the request fails with, in place of an answer. */
  error?: Error
}

export interface ScriptedWiki extends WikiApi {
  /** Fails when a request was not the expected one or an expected one was not made. */
  done(): void
}

export const get = (params: Params, answer: unknown): Expected => ({ method: 'get', params, answer })
export const post = (params: Params, answer: unknown): Expected => ({
  method: 'post',
  params,
  answer
})
export const edit = (params: Params, answer: unknown): Expected => ({
  method: 'edit',
  params,
  answer
})

const written = (method: string, params: Params): string =>
  `${method} ${JSON.stringify(Object.entries(params).sort(([a], [b]) => (a < b ? -1 : 1)))}`

export function scripted(...expected: Expected[]): ScriptedWiki {
  const left = [...expected]
  // Kept too, since the code under test may catch the failure.
  const unexpected: string[] = []
  const answer = async (method: Expected['method'], params: Params): Promise<unknown> => {
    const made = written(method, params)
    const next = left.shift()
    if (next === undefined || written(next.method, next.params) !== made) {
      const wanted = next === undefined ? 'none' : written(next.method, next.params)
      unexpected.push(`unexpected request\n  made: ${made}\n  expected: ${wanted}`)
      throw new Error(unexpected.at(-1))
    }
    if (next.error) throw next.error
    return structuredClone(next.answer)
  }
  return {
    get: params => answer('get', params),
    post: params => answer('post', params),
    edit: params => answer('edit', params),
    done() {
      const missed = left.map(({ method, params }) => `not asked: ${written(method, params)}`)
      const failures = [...unexpected, ...missed]
      if (failures.length) throw new Error(failures.join('\n'))
    }
  }
}
