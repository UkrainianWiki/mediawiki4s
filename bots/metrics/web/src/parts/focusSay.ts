/** Puts the focus on the first thing in which a person can say something on `card`. */
export function focusSay(card: HTMLElement | null): void {
  card
    ?.querySelector<HTMLElement>(':is(.decision__say button, .decision__say input):not(:disabled)')
    ?.focus()
}
