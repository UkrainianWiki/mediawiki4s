import { nextTick, ref, type Ref } from 'vue'

/** A button that opens a popover, and the text in it that says what the button is about. */
export interface Meaning {
  open: Readonly<Ref<boolean>>
  setOpen(isOpen: boolean): Promise<void>
}

/**
 * Opens and closes such a popover. The focus goes to its text, so that a screen reader reads it, and
 * back to the button when it is closed. `text` has to lie in an element of the role `dialog`.
 */
export function useMeaning(
  button: Readonly<Ref<HTMLElement | null>>,
  text: Readonly<Ref<HTMLElement | null>>
): Meaning {
  const open = ref(false)

  async function setOpen(isOpen: boolean): Promise<void> {
    // Read before it goes: the focus is to stay where a person has moved it.
    const hadFocus = text.value?.closest('[role=dialog]')?.contains(document.activeElement)
    open.value = isOpen
    // The popover looks first at whether its button has the focus, and then leaves it there.
    await nextTick()
    await nextTick()
    if (isOpen) text.value?.focus({ preventScroll: true })
    else if (hadFocus) button.value?.focus()
  }

  return { open, setOpen }
}
