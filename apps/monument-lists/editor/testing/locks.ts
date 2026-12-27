/** The locks of a browser, as far as the edits of photos use them: jsdom has none. */
export function oneAtATime(): LockManager {
  let held = false
  return {
    async request(_: string, __: object, use: (lock: unknown) => Promise<void>) {
      if (held) return use(null)
      held = true
      try {
        await use({})
      } finally {
        held = false
      }
    }
  } as unknown as LockManager
}
