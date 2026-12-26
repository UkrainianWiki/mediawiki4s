// Work that can wait until the browser has nothing else to do, one piece at a time, so that no
// keystroke waits for more than one.
type Task = () => void

// What is in view is waited for, and goes first.
const first = new Set<Task>()
const queue = new Set<Task>()
let scheduled = false

function schedule(): void {
  if (scheduled || (first.size === 0 && queue.size === 0)) return
  scheduled = true
  const run = (): void => {
    scheduled = false
    const from = first.size > 0 ? first : queue
    const [task] = from
    if (task) {
      from.delete(task)
      task()
    }
    schedule()
  }
  if (typeof requestIdleCallback === 'function') requestIdleCallback(run, { timeout: 500 })
  else setTimeout(run)
}

/** Returns what takes the task back. */
export function whenIdle(task: Task, urgent = false): () => void {
  const into = urgent ? first : queue
  into.add(task)
  schedule()
  return () => into.delete(task)
}
