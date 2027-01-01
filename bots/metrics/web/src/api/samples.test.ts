import { describe, expect, it } from 'vitest'

import budgetHeadingsProblem from './samples/budget-headings-problem.json'
import budgetHeadings from './samples/budget-headings.json'
import budgetMoveTried from './samples/budget-move-tried.json'
import budgetOffered from './samples/budget-offered.json'
import budgetPaymentSums from './samples/budget-payment-sums.json'
import budgetPayments from './samples/budget-payments.json'
import budgetProblems from './samples/budget-problems.json'
import budgetReadNew from './samples/budget-read-new.json'
import budgetReadRefused from './samples/budget-read-refused.json'
import budgetRead from './samples/budget-read.json'
import budgetMissing from './samples/budget-missing.json'
import budgetSpent from './samples/budget-spent.json'
import budgetStatement from './samples/budget-statement.json'
import budget from './samples/budget.json'
import checkNone from './samples/check-none.json'
import checkNotUsed from './samples/check-not-used.json'
import checkProblems from './samples/check-problems.json'
import decisionsNone from './samples/decisions-none.json'
import decisionsProblems from './samples/decisions-problems.json'
import decisionsTagged from './samples/decisions-tagged.json'
import decisions from './samples/decisions.json'
import undecided from './samples/undecided.json'
import documentRegister from './samples/document-register.json'
import names from './samples/names.json'
import people from './samples/people.json'
import projectEmpty from './samples/project-empty.json'
import project from './samples/project.json'
import publishedNone from './samples/published-none.json'
import publishedReadFailed from './samples/published-read-failed.json'
import publishedRead from './samples/published-read.json'
import published from './samples/published.json'
import refusal from './samples/refusal.json'
import reportActivitiesOnly from './samples/report-activities-only.json'
import reportGaps from './samples/report-gaps.json'
import reportHeld from './samples/report-held.json'
import reportLive from './samples/report-live.json'
import reportOld from './samples/report-old.json'
import reportReady from './samples/report-ready.json'
import runCounting from './samples/run-counting.json'
import runEndedIncomplete from './samples/run-ended-incomplete.json'
import runHeld from './samples/run-held.json'
import runIdle from './samples/run-idle.json'
import runWaits from './samples/run-waits.json'
import words from './samples/words.json'
import {
  activityStates,
  activitySteps,
  activityStepStates,
  completeness,
  decisionRules,
  failures,
  foundKinds,
  inputs,
  listSources,
  marks,
  peopleCountAs,
  problemRoles,
  progressUnits,
  reportFiles,
  reportStates,
  roles,
  runEnds,
  runStages,
  runStates,
  stepKinds,
  verdicts,
  publishedParts,
  publishedLevels,
  publishedSourceKinds,
  cannotReadPublished,
  findingKinds,
  findingNames,
  remarkKinds,
  notReadReasons,
  readStates,
  readAsks,
  readDocuments,
  readReasons,
  budgetFills,
  budgetSourceKinds,
  budgetChecks,
  pageNotCompared,
  linkedFrom,
  budgetProblemReasons,
  spentNotCompared,
  unusedReasons,
  expenseColumns,
  expenseQuestions,
  expenseProblems,
  expenseNotes,
  expenseFilesProblems,
  separators,
  paymentKinds,
  dateOrders,
  trueDateKinds,
  decimals,
  changedNumberKinds,
  type BudgetAnswer,
  type BudgetLineView,
  type BudgetOfferedAnswer,
  type BudgetPreviewAnswer,
  type ExpenseHeadingsAnswer,
  type MoveTriedView,
  type CheckView,
  type DecisionsView,
  type DocumentView,
  type HeldReportView,
  type LiveReportView,
  type NamesView,
  type PaidSumsView,
  type PaymentsAnswer,
  type PeopleView,
  type ProjectView,
  type PublishedView,
  type ReadAnswer,
  type Refusal,
  type ReportView,
  type RunView,
  type UndecidedView
} from './types'

/** `T` as TypeScript types a JSON file: a union of strings is any string. */
type Json<T> = T extends string
  ? string
  : T extends readonly (infer A)[]
    ? Json<A>[]
    : T extends object
      ? { [K in keyof T]: Json<T[K]> }
      : T

/** The names of the fields of a sample, at any depth, that its type `T` lacks. */
type Unknown<S, T> = S extends readonly (infer A)[]
  ? Unknown<A, T extends readonly (infer B)[] ? B : never>
  : S extends object
    ? {
        [K in keyof S]-?: K extends keyof NonNullable<T> ? Unknown<S[K], NonNullable<T>[K]> : K
      }[keyof S]
    : never

type NoneOf<T> = [T] extends [never] ? true : { unknown: T }

// `npm run check` fails here when a sample has a field that its type lacks; one that the type has
// and the sample lacks fails at its `satisfies` below.
const nothingUnknown: true[] = [
  true satisfies NoneOf<Unknown<typeof project, ProjectView>>,
  true satisfies NoneOf<Unknown<typeof projectEmpty, ProjectView>>,
  true satisfies NoneOf<Unknown<typeof documentRegister, DocumentView>>,
  true satisfies NoneOf<Unknown<typeof names, NamesView>>,
  true satisfies NoneOf<Unknown<typeof checkNone, CheckView>>,
  true satisfies NoneOf<Unknown<typeof checkNotUsed, CheckView>>,
  true satisfies NoneOf<Unknown<typeof checkProblems, CheckView>>,
  true satisfies NoneOf<Unknown<typeof runIdle, RunView>>,
  true satisfies NoneOf<Unknown<typeof runCounting, RunView>>,
  true satisfies NoneOf<Unknown<typeof runEndedIncomplete, RunView>>,
  true satisfies NoneOf<Unknown<typeof runWaits, RunView>>,
  true satisfies NoneOf<Unknown<typeof runHeld, RunView>>,
  true satisfies NoneOf<Unknown<typeof reportHeld, HeldReportView>>,
  true satisfies NoneOf<Unknown<typeof reportLive, LiveReportView>>,
  true satisfies NoneOf<Unknown<typeof reportReady, ReportView>>,
  true satisfies NoneOf<Unknown<typeof reportActivitiesOnly, ReportView>>,
  true satisfies NoneOf<Unknown<typeof reportGaps, ReportView>>,
  true satisfies NoneOf<Unknown<typeof reportOld, ReportView>>,
  true satisfies NoneOf<Unknown<typeof people, PeopleView>>,
  true satisfies NoneOf<Unknown<typeof decisions, DecisionsView>>,
  true satisfies NoneOf<Unknown<typeof decisionsNone, DecisionsView>>,
  true satisfies NoneOf<Unknown<typeof decisionsTagged, DecisionsView>>,
  true satisfies NoneOf<Unknown<typeof decisionsProblems, DecisionsView>>,
  true satisfies NoneOf<Unknown<typeof undecided, UndecidedView>>,
  true satisfies NoneOf<Unknown<typeof published, PublishedView>>,
  true satisfies NoneOf<Unknown<typeof publishedNone, PublishedView>>,
  true satisfies NoneOf<Unknown<typeof publishedRead, ReadAnswer>>,
  true satisfies NoneOf<Unknown<typeof publishedReadFailed, ReadAnswer>>,
  true satisfies NoneOf<Unknown<typeof budget, BudgetAnswer>>,
  true satisfies NoneOf<Unknown<typeof budgetProblems, BudgetAnswer>>,
  true satisfies NoneOf<Unknown<typeof budgetSpent, BudgetAnswer>>,
  true satisfies NoneOf<Unknown<typeof budgetHeadings, ExpenseHeadingsAnswer>>,
  true satisfies NoneOf<Unknown<typeof budgetHeadingsProblem, ExpenseHeadingsAnswer>>,
  true satisfies NoneOf<Unknown<typeof budgetRead, BudgetPreviewAnswer>>,
  true satisfies NoneOf<Unknown<typeof budgetReadNew, BudgetPreviewAnswer>>,
  true satisfies NoneOf<Unknown<typeof budgetReadRefused, BudgetPreviewAnswer>>,
  true satisfies NoneOf<Unknown<typeof budgetOffered, BudgetOfferedAnswer>>,
  true satisfies NoneOf<Unknown<typeof budgetMoveTried, MoveTriedView>>,
  true satisfies NoneOf<Unknown<typeof budgetPaymentSums, PaidSumsView>>,
  true satisfies NoneOf<Unknown<typeof refusal, Refusal>>
]

describe('The samples of the API', () => {
  it('have no field that the types lack', () => {
    expect(nothingUnknown).not.toContain(false)
  })

  it('of a project have the files by their roles, in the order of the types', () => {
    for (const sample of [
      project satisfies Json<ProjectView>,
      projectEmpty satisfies Json<ProjectView>
    ]) {
      expect(sample.files.map((file) => file.role)).toEqual(roles)
    }
    expect(project.cannotCount).toBeNull()
    expect(projectEmpty.cannotCount).toBeTypeOf('string')
    expect(projectEmpty.settingsProblem).toBeTypeOf('string')
  })

  it('of a document have a cell for each column', () => {
    const sample = documentRegister satisfies Json<DocumentView>
    expect(roles).toContain(sample.role)
    for (const row of sample.rows) expect(row.cells).toHaveLength(sample.columns.length)
  })

  it('of a list of names have its text', () => {
    expect((names satisfies Json<NamesView>).text).toContain('ExampleUser')
  })

  it('of a check have problems of known roles', () => {
    expect((checkNone satisfies Json<CheckView>).problems).toEqual([])
    expect((checkNotUsed satisfies Json<CheckView>).notUsed.missing).toEqual(['directions.tsv'])
    expect(checkNotUsed.targetYears).toEqual([])
    const sample = checkProblems satisfies Json<CheckView>
    expect(sample.targetYears).toEqual([2025, 2026])
    for (const problem of sample.problems) expect(problemRoles).toContain(problem.role)
  })

  it('of a run have known states', () => {
    for (const sample of [
      runIdle satisfies Json<RunView>,
      runCounting satisfies Json<RunView>,
      runEndedIncomplete satisfies Json<RunView>,
      runWaits satisfies Json<RunView>,
      runHeld satisfies Json<RunView>
    ]) {
      expect(runStates).toContain(sample.state)
      if (sample.step) expect(stepKinds).toContain(sample.step.kind)
      if (sample.ended) expect(runEnds).toContain(sample.ended)
      for (const activity of sample.activities) {
        expect(activityStates).toContain(activity.state)
        if (activity.failure) expect(failures).toContain(activity.failure)
        for (const { step, state } of activity.steps) {
          expect(activitySteps).toContain(step)
          expect(activityStepStates).toContain(state)
        }
      }
    }
    expect(runIdle.state).toBe('idle')
    expect(runCounting.step.kind).toBe('count')
    expect(runCounting.progress.pass).toEqual({ wikis: ['uk.wikipedia'], percent: 60 })
    expect(runCounting.progress.stages).toEqual(runStages)
    expect(progressUnits).toContain(runCounting.progress.unit)
    expect(runEndedIncomplete.ended).toBe('incomplete')
    expect(runWaits.waits).toBe(true)
    expect(runHeld.held).toEqual({ counted: 1, of: 3 })
  })

  it('of a report have known words, and a figure that is not known as null', () => {
    for (const sample of [
      reportReady satisfies Json<ReportView>,
      reportActivitiesOnly satisfies Json<ReportView>,
      reportGaps satisfies Json<ReportView>,
      reportOld satisfies Json<ReportView>,
      (reportHeld satisfies Json<HeldReportView>).report,
      (reportLive satisfies Json<LiveReportView>).report
    ]) {
      expect(reportStates).toContain(sample.state)
      for (const name of sample.files) expect(reportFiles).toContain(name)
      for (const name of sample.changed) expect(inputs).toContain(name)
      for (const name of sample.newer) expect([...reportFiles, 'people.tsv']).toContain(name)
    }
    expect(completeness).toContain(reportReady.report.completeness)
    expect(reportGaps.report.completeness).toBe('gaps')
    for (const { failure } of [...reportReady.report.notCounted, ...reportReady.report.notFollowed]) {
      if (failure !== null) expect(failures).toContain(failure)
    }
    expect(reportReady.report.whole.people[1]!.method.value).toBeNull()
    expect(reportReady.report.activities.flatMap((of) => of.notes).join(' ')).toContain('?oldid=')
    expect(reportActivitiesOnly.report.whole).toBeNull()
    expect(reportOld.report).toBeNull()
    expect(reportHeld.report.report.notCounted.map(({ failure }) => failure)).toEqual([
      'skipped',
      'skipped'
    ])
    expect(reportHeld.existing).toEqual({ counted: 3, of: 3 })
  })

  it('of a report of a count that runs have what waits, and the targets that are reached', () => {
    const { number, report } = reportLive
    expect(number).toBe(runCounting.live)
    expect(report.report.notCounted.map(({ failure }) => failure)).toContain('waiting')
    expect(report.certain).toEqual([{ metric: 'files', programme: null }])
  })

  it('of people say what each counts as', () => {
    const sample = people satisfies Json<PeopleView>
    expect(sample.people).not.toEqual([])
    for (const person of sample.people) expect(peopleCountAs).toContain(person.countsAs)
  })

  it('of decisions have known rules and verdicts', () => {
    const sample = decisions satisfies Json<DecisionsView>
    for (const card of sample.cards) {
      expect(decisionRules).toContain(card.rule)
      if (card.verdict !== null) expect(verdicts).toContain(card.verdict)
      expect(card.canDecide).toBe(card.rule !== 'named')
      for (const one of card.compared) {
        for (const { kind } of one.found) expect(foundKinds).toContain(kind)
      }
      for (const { source } of card.lists) expect(listSources).toContain(source)
    }
    const waiting = sample.cards.filter(
      (card) => card.compared.length > 0 && card.canDecide && card.verdict === null
    )
    expect(waiting).toHaveLength(sample.undecided)
    expect((undecided satisfies Json<UndecidedView>).undecided).toBe(sample.undecided)
    expect((decisionsTagged satisfies Json<DecisionsView>).cards[0]?.rule).toBe('tagged')
    expect((decisionsNone satisfies Json<DecisionsView>).cards).toEqual([])
    expect((decisionsProblems satisfies Json<DecisionsView>).problems).toHaveLength(1)
  })

  it('of a published report have each figure once, by which the findings name them', () => {
    const sample = published satisfies Json<PublishedView>
    const ids = sample.figures.map((figure) => figure.id)
    expect(new Set(ids).size).toBe(ids.length)
    const findings = [...sample.findings, ...sample.explained.map((of) => of.finding)]
    expect(sample.explained).toHaveLength(1)
    for (const finding of findings) {
      expect(findingKinds).toContain(finding.kind)
      for (const id of finding.figures) expect(ids).toContain(id)
      for (const remark of finding.remarks) expect(remarkKinds).toContain(remark.kind)
    }
    for (const one of sample.notRead) expect(notReadReasons).toContain(one.reason)
  })

  it('of a project with nothing published say why, and what is wrong with a file', () => {
    const sample = publishedNone satisfies Json<PublishedView>
    expect(cannotReadPublished).toContain(sample.cannotRead)
    expect(sample.notRead).toBeNull()
    expect(sample.problems[0]).toMatchObject({ role: 'published', file: 'published-2025.tsv' })
  })

  it('of a reading ask what is to be kept, or say why there is none', () => {
    const asks = publishedRead satisfies Json<ReadAnswer>
    expect(asks.state).toBe('asks')
    expect(asks.read).not.toBeNull()
    expect(asks.changes.map(({ before, now }) => [before, now])).toEqual([
      [222, 200],
      [null, 5]
    ])
    expect(asks.dropped.directions).toHaveLength(1)
    const failed = publishedReadFailed satisfies Json<ReadAnswer>
    expect(failed).toMatchObject({ state: 'failed', read: null, problem: { reason: 'not-now' } })
  })

  it('of a budget have sums of known sources, and the findings that are explained apart', () => {
    const sample = budget satisfies Json<BudgetAnswer>
    const ids = sample.sources.map((source) => source.id)
    for (const source of sample.sources) {
      expect(budgetSourceKinds).toContain(source.kind)
      expect(budgetFills).toContain(source.fills)
    }
    const [fund] = sample.shown
    const lines = fund!.lines satisfies Json<BudgetLineView>[]
    for (const line of lines) {
      expect(ids).toContain(line.nameFrom)
      for (const id of line.granted.sources) expect(ids).toContain(id)
    }
    expect(lines[0]!.under[0]!.pays).toMatchObject({ programmes: ['photos'], inherited: true })
    expect(fund!.findings.map((of) => of.check)).toContain('published-differs')
    for (const of of fund!.findings) expect(budgetChecks).toContain(of.check)
    expect(fund!.explained).toHaveLength(1)
  })

  it('of a budget that does not read say where, and show nothing', () => {
    const sample = budgetProblems satisfies Json<BudgetAnswer>
    expect(sample).toMatchObject({ canSave: false, shown: [] })
    expect(sample.problems[0]).toMatchObject({ role: 'budget', file: 'lines.tsv' })
  })

  it('of what was spent tell what is counted, what is not and what is to be paired', () => {
    const sample = budgetSpent satisfies Json<BudgetAnswer>
    const lines = sample.shown[0]!.lines satisfies Json<BudgetLineView>[]
    const [contests, lessons] = lines
    expect(contests!.under[1]).toMatchObject({ over: true, spent: { atLeast: true } })
    expect(contests!.under[1]!.left!.amount).toMatch(/^-/)
    expect(lessons!.moves).toEqual(contests!.under[0]!.moves)
    expect(sample.shown[0]!.findings.map((of) => of.check)).toContain('over-budget')
    for (const one of sample.unused) expect(unusedReasons).toContain(one.reason)
    const known = lines.flatMap((line) => [line, ...line.under]).map((line) => line.key)
    for (const way of sample.ways) {
      for (const key of way.likely ?? []) expect(known).toContain(key)
    }
    expect(sample.repeated).toHaveLength(1)
    expect(sample.uncounted.paid.rows).toBe(3)
    const [read, undated] = sample.tables.chosen
    expect(read!.problem).toBeNull()
    expect(undated!.problem!.problem).toBe('unanswered')
    for (const one of undated!.problem!.questions) expect(expenseQuestions).toContain(one.question)
  })

  it('of a move that is tried tell what both lines have after it', () => {
    const { from, to } = budgetMoveTried satisfies Json<MoveTriedView>
    expect(from).toMatchObject({ granted: '350.0', over: false })
    expect(to.left).toEqual({ amount: '450.5', atMost: true })
  })

  it('of what payments come to keep received money and currencies apart', () => {
    const { paid, received } = budgetPaymentSums satisfies Json<PaidSumsView>
    expect(paid.sums.map(({ currency }) => currency)).toEqual(['EUR', 'USD'])
    expect(received).toMatchObject({ rows: 1, sums: [{ currency: 'USD', amount: '20' }] })
  })

  it('of the payments of a statement tell where each stands, and the budget their sums', () => {
    const sample = budgetPayments satisfies Json<PaymentsAnswer>
    const budget = budgetStatement satisfies Json<BudgetAnswer>
    expect(sample.version).toBe(budget.payments.version)
    expect(sample.payments.map((of) => of.document)).toEqual(['14', '13', '12', '11'])
    const [fee, open, , divided] = sample.payments
    expect(fee!.parts[0]).toMatchObject({ noGrant: true, line: null, reason: null })
    expect(open).toMatchObject({ choice: null, parts: [{ reason: 'no-line' }] })
    expect(open!.suggested).toMatchObject([{ key: 'example-postage' }])
    expect(divided!.choice!.map((of) => of.part)).toEqual(['350', '50'])
    expect(budget.payments.noGrant!.paid.sums).toEqual([{ currency: 'USD', amount: '5' }])
    expect(JSON.stringify(budget)).not.toContain(open!.payee)
    // One of them is in two statements, and no account is told.
    expect(budget.joined).toEqual([{ table: 'statement.csv', other: 'later.csv', payments: 1 }])
    expect(open!.others).toEqual([{ table: 'later.csv', row: 2, written: '' }])
    expect(JSON.stringify([sample, budget])).not.toContain('XX00')
  })

  it('of categories make what was spent, and the budget has their names', () => {
    const budget = budgetStatement satisfies Json<BudgetAnswer>
    const [all] = budget.byCategory
    expect(all!.sums).toEqual([
      { category: 'postage', amount: '90' },
      { category: 'prizes', amount: '350' },
      { category: null, amount: '50' }
    ])
    expect(budget.shown[0]!.total.categories).toEqual(all!.sums)
    expect(budget.categories.all[0]).toEqual({ key: 'prizes', name: 'Prizes', payments: 1 })
    expect(budget.categories.offered).toEqual([])
    expect(budgetSpent.categories.offered.map((of) => of.language)).toEqual(['en', 'uk'])
    const divided = budgetPayments.payments[3]!
    expect(divided.parts.map((of) => of.category)).toEqual(['prizes', null])
  })

  it('of all that was spent name the funds of which no table tells', () => {
    const sample = budgetMissing satisfies Json<BudgetAnswer>
    expect(sample.allSpent).toMatchObject({ missingFunds: ['camp'], atLeast: true })
    // The page can name it, and shows nothing as spent of it.
    expect(sample.funds.find((of) => of.id === 'camp')).toMatchObject({ name: 'Camp' })
    const camp = sample.shown.find((of) => of.fund === 'camp')
    expect(camp).toMatchObject({ until: null, total: { spent: null } })
    expect(sample.byCategory[0]).toMatchObject({ funds: ['main'], atLeast: true })
    for (const other of [budgetSpent, budgetStatement]) {
      expect(other.allSpent.missingFunds).toEqual([])
    }
  })

  it('of the columns of a table have proposals, or say why there are none', () => {
    const sample = budgetHeadings satisfies Json<ExpenseHeadingsAnswer>
    expect(sample.columns.map((column) => column.proposal)).toEqual(['date', 'amount', null])
    for (const column of sample.columns.slice(0, 2)) {
      expect(expenseColumns).toContain(column.proposal)
    }
    const problem = budgetHeadingsProblem satisfies Json<ExpenseHeadingsAnswer>
    expect(problem.columns).toEqual([])
    expect(expenseProblems).toContain(problem.problem.problem)
  })

  it('of a workbook have the id to keep it by, or say why there is none', () => {
    const report = budgetRead satisfies Json<BudgetPreviewAnswer>
    expect(report).toMatchObject({ newFund: false, leavesGranted: true, problem: null })
    expect(report.grantedDiffers).toHaveLength(2)
    const plan = budgetReadNew satisfies Json<BudgetPreviewAnswer>
    expect(plan).toMatchObject({ newFund: true, fund: { id: null }, revenues: 1 })
    const refused = budgetReadRefused satisfies Json<BudgetPreviewAnswer>
    expect(refused.read).toBeNull()
    expect(budgetProblemReasons).toContain(refused.problem.reason)
  })

  it('of the spreadsheets offered say from which page they are', () => {
    const sample = budgetOffered satisfies Json<BudgetOfferedAnswer>
    for (const sheet of sample.sheets) {
      for (const page of sheet.from) expect(linkedFrom).toContain(page)
    }
    expect(notReadReasons).toContain(sample.sheets[1]!.problem!.reason)
  })

  it('of its words are those of the types, none more and none less', () => {
    expect(words).toEqual({
      roles,
      problemRoles,
      runStates,
      activityStates,
      runStages,
      progressUnits,
      activitySteps,
      activityStepStates,
      stepKinds,
      runEnds,
      reportStates,
      reportFiles,
      inputs,
      marks,
      completeness,
      failures,
      peopleCountAs,
      decisionRules,
      verdicts,
      foundKinds,
      listSources,
      publishedParts,
      publishedLevels,
      publishedSourceKinds,
      cannotReadPublished,
      findingKinds,
      findingNames,
      remarkKinds,
      notReadReasons,
      readStates,
      readAsks,
      readDocuments,
      readReasons,
      budgetFills,
      budgetSourceKinds,
      budgetChecks,
      pageNotCompared,
      linkedFrom,
      budgetProblemReasons,
      spentNotCompared,
      unusedReasons,
      expenseColumns,
      expenseQuestions,
      expenseProblems,
      expenseNotes,
      expenseFilesProblems,
      separators,
      paymentKinds,
      dateOrders,
      trueDateKinds,
      decimals,
      changedNumberKinds
    })
  })

  it('of a refusal say why', () => {
    expect((refusal satisfies Json<Refusal>).why).not.toBe('')
  })
})
