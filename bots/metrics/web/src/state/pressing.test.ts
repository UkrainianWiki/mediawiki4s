import { afterEach, expect, it, vi } from 'vitest'

import { whenLetGo } from './pressing'

const mouse = (type: string, button = 0) => document.body.dispatchEvent(new MouseEvent(type, { button, bubbles: true }))
const key = () => document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', bubbles: true }))

afterEach(() => void mouse('mouseup'))

it('waits while the first button is held down, and no longer', () => {
  const act = vi.fn()
  mouse('mousedown')
  whenLetGo(act)
  expect(act).not.toHaveBeenCalled()
  mouse('mouseup')
  expect(act).toHaveBeenCalledTimes(1)
})

it.each([1, 2])('does not wait for the button %i, whose menu may take the end of the press', (button) => {
  const act = vi.fn()
  mouse('mousedown', button)
  whenLetGo(act)
  expect(act).toHaveBeenCalledTimes(1)
})

it.each([
  ['a menu', () => mouse('contextmenu')],
  ['a key', key],
  ['another window', () => window.dispatchEvent(new FocusEvent('blur'))]
] as [string, () => void][])('waits no longer once there is %s', (_, happens) => {
  const [before, after] = [vi.fn(), vi.fn()]
  mouse('mousedown')
  whenLetGo(before)
  happens()
  expect(before).toHaveBeenCalledTimes(1)
  whenLetGo(after)
  expect(after).toHaveBeenCalledTimes(1)
})
