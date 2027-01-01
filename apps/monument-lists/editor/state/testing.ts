// What the tests of the state share: a storage in memory.

export function memory({ broken = false } = {}): Storage {
  const items = new Map<string, string>()
  const use = <T>(value: () => T): T => {
    if (broken) throw new Error('the storage is full or closed')
    return value()
  }
  return {
    get length() {
      return items.size
    },
    key: index => use(() => [...items.keys()][index] ?? null),
    getItem: key => use(() => items.get(key) ?? null),
    setItem: (key, value) => use(() => void items.set(key, value)),
    removeItem: key => use(() => void items.delete(key)),
    clear: () => use(() => items.clear())
  }
}
