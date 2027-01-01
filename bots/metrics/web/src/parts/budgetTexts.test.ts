import { describe, expect, it } from 'vitest'
import type { BudgetFindingView } from '../api/types'
import { findingText } from './budgetTexts'

const over: BudgetFindingView = {
  key: 'over',
  check: 'over-budget',
  line: 'example-prizes',
  column: 'granted',
  sum: '400.50',
  other: '462.50',
  atLeast: false
}

describe('What is told of the money spent', () => {
  it('names the line, or the whole fund', () => {
    const line = findingText(over, 'Example prizes')
    const fund = findingText({ ...over, line: null }, '')
    expect(line).toContain('Example prizes')
    expect(line).toMatch(/400.50.*462.50/)
    expect(fund).toMatch(/whole fund.*400.50.*462.50/)
  })

  it('has the sum of the report before that of the payments', () => {
    const differs: BudgetFindingView = { ...over, check: 'spent-differs', column: 'reported' }
    expect(findingText(differs, 'Example prizes')).toMatch(/report.*400.50.*payments.*462.50/)
    expect(findingText({ ...differs, line: null }, '')).toMatch(/total.*400.50.*462.50/)
  })
})
