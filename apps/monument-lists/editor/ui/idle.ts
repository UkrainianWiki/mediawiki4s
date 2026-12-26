// Work that can wait until the browser has nothing else to do, one piece at a time, so that no
// keystroke waits for more than one.
type Task = () => void

const queue = new Set<Task>()
let scheduled = false

function schedule(): void {
  if (scheduled || queue.size === 0) return
  scheduled = true
  const run = (): void => {
    scheduled = false
    const [task] = queue
    if (task) {
      queue.delete(task)
      task()
    }
    schedule()
  }
  if (typeof requestIdleCallback === 'function') requestIdleCallback(run, { timeout: 500 })
  else setTimeout(run)
}

/** Returns what takes the task back. */
export function whenIdle(task: Task): () => void {
  queue.add(task)
  schedule()
  return () => queue.delete(task)
}
