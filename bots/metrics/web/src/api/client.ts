import type {
  BudgetAnswer,
  BudgetExplainRequest,
  BudgetFundsRequest,
  BudgetKeepRequest,
  BudgetLineRequest,
  BudgetOfferedAnswer,
  BudgetPreviewAnswer,
  BudgetReadRequest,
  CategoriesRequest,
  CheckView,
  DecisionRequest,
  DecisionsView,
  DirectionPairRequest,
  DocumentView,
  ExpenseHeadingsAnswer,
  ExpenseHeadingsRequest,
  ExpenseTablesRequest,
  ExplainRequest,
  HeldReportView,
  KeptView,
  LinePairsRequest,
  LiveReportView,
  MoveRemoval,
  MoveRequest,
  MoveTriedView,
  NamesView,
  PairRequest,
  PaidSumsView,
  PaymentName,
  PaymentsAnswer,
  PaymentsRequest,
  PeopleView,
  ProjectView,
  PublishedView,
  RatesRequest,
  ReadAnswer,
  ReportFile,
  ReportView,
  Role,
  RunView,
  Settings,
  UndecidedView
} from './types'

const notFound = 404
const misdirected = 421

/**
 * A request that was not done. `gone`: the bot does not run at this address any more; it gave no
 * answer at all, or one that its API never gives, as another program that has taken the port does.
 * `refused`: it answered that it did not do it, and `why`, in its own words, when it said so.
 */
export class ApiFailure extends Error {
  readonly kind: 'refused' | 'gone'
  readonly status?: number
  readonly why?: string

  constructor(kind: 'refused' | 'gone', status?: number, why?: string) {
    super(why ?? (status === undefined ? 'no answer' : `status ${status}`))
    this.name = 'ApiFailure'
    this.kind = kind
    this.status = status
    this.why = why
  }
}

/** The project as it is now. */
export function getProject(): Promise<ProjectView> {
  return ask('GET', ['project'])
}

/** Saves the settings and gives the project with them. */
export function putSettings(settings: Settings): Promise<ProjectView> {
  return ask('PUT', ['project', 'settings'], settings)
}

export function getDocument(role: Role): Promise<DocumentView> {
  return ask('GET', ['documents', role])
}

/** The list of names `file`, by the name that the register or a problem gives it. */
export function getNames(file: string): Promise<NamesView> {
  return ask('GET', ['names', file])
}

/** The problems of the files for a count of `year`. */
export function check(year: number): Promise<CheckView> {
  return ask('POST', ['check'], { year })
}

/**
 * Starts a count and gives its first state.
 *
 * @param keep whether answers kept from earlier counts are used whatever their age
 * @param history whether the edits are read from the edit history files
 * @param targetsOf the other year whose targets it is compared with; its own without one
 */
export function startRun(
  year: number,
  keep: boolean,
  history: boolean,
  targetsOf?: number
): Promise<RunView> {
  return ask('POST', ['runs'], { year, keep, history, targetsOf })
}

export function getRun(): Promise<RunView> {
  return ask('GET', ['runs', 'current'])
}

export function stopRun(): Promise<RunView> {
  return ask('POST', ['runs', 'current', 'stop'])
}

/** What a person may say of an activity of the count. */
export type ActivityWord = 'skip' | 'later' | 'continue'

/** Says it of the activity of that id; refused when that comes too late. */
export function tellOfActivity(word: ActivityWord, activity: string): Promise<RunView> {
  return ask('POST', ['runs', 'current', word], { activity })
}

/** Skips every activity that is not listed or counted yet. */
export function finishRun(): Promise<RunView> {
  return ask('POST', ['runs', 'current', 'finish'], {})
}

/** The partial report that the bot holds in memory. */
export function getHeldReport(): Promise<HeldReportView> {
  return ask('GET', ['runs', 'current', 'report'])
}

/** The report of what the count that runs has counted so far. */
export function getLiveReport(): Promise<LiveReportView> {
  return ask('GET', ['runs', 'current', 'live'])
}

/** Whom that count has counted so far for the activity of that id. */
export function getLivePeople(activity: string): Promise<PeopleView> {
  return ask('GET', ['runs', 'current', 'people', activity])
}

/** Writes the partial report over the year's. */
export function saveHeldReport(): Promise<RunView> {
  return ask('POST', ['runs', 'current', 'report', 'save'], {})
}

/** The report of `year`, and whether it is still what a count would give. */
export function getReport(year: number): Promise<ReportView> {
  return ask('GET', ['reports', `${year}`])
}

/** The text of a file of the report, one of its `files`. */
export async function getReportFile(year: number, name: ReportFile): Promise<string> {
  const answer = await send('GET', ['reports', `${year}`, 'files', name])
  if (answer.ok && answer.type.startsWith('text/plain')) return answer.text
  throw failure(answer)
}

/** Whom the activity of that id counted, by the year's saved report. */
export function getPeople(year: number, activity: string): Promise<PeopleView> {
  return ask('GET', ['reports', `${year}`, 'people', activity])
}

/** How many decisions of `year` wait, without the names that `getDecisions` gives. */
export function getUndecided(year: number): Promise<UndecidedView> {
  return ask('GET', ['reports', `${year}`, 'undecided'])
}

/** The differences and decisions of the report of `year`. */
export function getDecisions(year: number): Promise<DecisionsView> {
  return ask('GET', ['reports', `${year}`, 'decisions'])
}

/**
 * Saves one decision and gives them all with it. Refused with 412, and nothing is saved, when the
 * file is not of the `version` any more.
 */
export function putDecision(year: number, decision: DecisionRequest): Promise<DecisionsView> {
  return ask('PUT', ['reports', `${year}`, 'decisions'], decision)
}

/** Puts back the last table that a count kept aside, when there is none in its place. */
export function restoreDecisions(year: number): Promise<DecisionsView> {
  return ask('POST', ['reports', `${year}`, 'decisions', 'restore'], {})
}

/** What the project has of the published report of `year`. */
export function getPublished(year: number): Promise<PublishedView> {
  return ask('GET', published(year))
}

/**
 * Reads the published report again, which may take minutes. It is saved, unless the answer asks a
 * person first. Refused with 409 while it is being read already.
 */
export function readPublished(year: number): Promise<ReadAnswer> {
  return ask('POST', published(year, 'read'), {})
}

/** Keeps the reading that asked. Refused with 412 when the table was changed meanwhile. */
export function keepPublished(year: number, read: string): Promise<KeptView> {
  return ask('POST', published(year, 'keep'), { read })
}

/** Pairs the published name of a programme. Refused with 412 when the file or the table of the
 * figures was changed. */
export function putPair(year: number, pair: PairRequest): Promise<PublishedView> {
  return ask('PUT', published(year, 'names'), pair)
}

/** Pairs the published name of a direction. Refused with 412 as `putPair` is. */
export function putDirectionPair(year: number, pair: DirectionPairRequest): Promise<PublishedView> {
  return ask('PUT', published(year, 'directions'), pair)
}

/** Explains findings, or none of them: refused with 412 when the file was changed, and with 404 when
 * one is not found any more. */
export function putExplained(year: number, explained: ExplainRequest): Promise<PublishedView> {
  return ask('PUT', published(year, 'explained'), explained)
}

/** Has the sheets read from a workbook of the project's folder, or for `null` from the network. */
export function putWorkbook(year: number, file: string | null): Promise<PublishedView> {
  return ask('PUT', published(year, 'workbook'), { file })
}

function published(year: number, ...path: string[]): string[] {
  return ['reports', `${year}`, 'published', ...path]
}

/** The budget of the project's funds in `year`. */
export function getBudget(year: number): Promise<BudgetAnswer> {
  return ask('GET', ['budget', `${year}`])
}

/** The spreadsheets that the pages of the grant and of the report of `year` link to. */
export function getOfferedSheets(year: number): Promise<BudgetOfferedAnswer> {
  return ask('POST', ['budget', 'offered'], { year })
}

/** Reads a workbook and gives what it would change. Nothing is saved, and the bot has only the last
 * one waiting to be kept. */
export function readBudget(asked: BudgetReadRequest): Promise<BudgetPreviewAnswer> {
  return ask('POST', ['budget', 'read'], asked)
}

/** Keeps what was read. Refused with 412 when a file of the budget was changed meanwhile, and as
 * every save of the budget with 409 while a count runs. */
export function keepBudget(asked: BudgetKeepRequest): Promise<BudgetAnswer> {
  return ask('POST', ['budget', 'keep'], asked)
}

/** Says what the line `key` of `fund` pays for; the total takes a note alone. */
export function putBudgetLine(
  fund: string,
  key: string,
  asked: BudgetLineRequest
): Promise<BudgetAnswer> {
  return ask('PUT', ['budget', 'lines', fund, key], asked)
}

export function putFunds(asked: BudgetFundsRequest): Promise<BudgetAnswer> {
  return ask('PUT', ['budget', 'funds'], asked)
}

/** Explains findings of the budget; an empty reason takes that back. */
export function putBudgetExplained(asked: BudgetExplainRequest): Promise<BudgetAnswer> {
  return ask('PUT', ['budget', 'explained'], asked)
}

/** The columns of a table of expenses, or why it has none. */
export function getHeadings(asked: ExpenseHeadingsRequest): Promise<ExpenseHeadingsAnswer> {
  return ask('POST', ['budget', 'expenses', 'headings'], asked)
}

/** Chooses the tables of expenses, all at once; `version` is the tables' own. */
export function putExpenses(asked: ExpenseTablesRequest): Promise<BudgetAnswer> {
  return ask('PUT', ['budget', 'expenses'], asked)
}

/** Pairs the ways in which tables name lines with lines. */
export function putLinePairs(asked: LinePairsRequest): Promise<BudgetAnswer> {
  return ask('PUT', ['budget', 'expense-lines'], asked)
}

/** Puts these rates in place of all of the project's. */
export function putRates(asked: RatesRequest): Promise<BudgetAnswer> {
  return ask('PUT', ['budget', 'rates'], asked)
}

/** Moves money from a line to another. */
export function postMove(asked: MoveRequest): Promise<BudgetAnswer> {
  return ask('POST', ['budget', 'moves'], asked)
}

/** What both lines would have after a move. Nothing is kept, so it is answered during a count too. */
export function tryMove(asked: MoveRequest): Promise<MoveTriedView> {
  return ask('POST', ['budget', 'moves', 'tried'], asked)
}

/** Takes a move back, which is found by all that it has. */
export function removeMove(asked: MoveRemoval): Promise<BudgetAnswer> {
  return ask('POST', ['budget', 'moves', 'remove'], asked)
}

/** The payments of `year`, with whom they were paid to: asked for only while their list is open. */
export function getPayments(year: number): Promise<PaymentsAnswer> {
  return ask('GET', ['budget', 'payments', `${year}`])
}

/** Says for some payments which lines and categories they are of, for all of them or for none. */
export function putPayments(asked: PaymentsRequest): Promise<BudgetAnswer> {
  return ask('PUT', ['budget', 'payments'], asked)
}

/** What payments come to. Nothing is kept, so it is answered during a count too. */
export function sumPayments(payments: PaymentName[]): Promise<PaidSumsView> {
  return ask('POST', ['budget', 'payments', 'sums'], { payments })
}

/** Puts another list in place of the project's categories. */
export function putCategories(asked: CategoriesRequest): Promise<BudgetAnswer> {
  return ask('PUT', ['budget', 'categories'], asked)
}

type Method = 'GET' | 'POST' | 'PUT'

interface Answer {
  ok: boolean
  status: number
  /** Its content type. */
  type: string
  text: string
}

/**
 * The answer to a request of the API, as JSON. It is taken to be what `types.ts` says of it: the bot
 * that serves the page wrote both.
 */
async function ask<A>(method: Method, path: string[], body?: object): Promise<A> {
  const answer = await send(method, path, body)
  const json = parsed(answer.text)
  if (answer.ok && json) return json as A
  throw failure(answer)
}

/** Asks the API. The address is relative to the page's, which holds the token. */
async function send(method: Method, path: string[], body?: object): Promise<Answer> {
  const address = ['api', ...path.map(encodeURIComponent)].join('/')
  try {
    const response = await fetch(address, {
      method,
      // The API takes a changing request only as JSON, one without a body too.
      headers: method === 'GET' ? {} : { 'Content-Type': 'application/json' },
      body: body && JSON.stringify(body)
    })
    return {
      ok: response.ok,
      status: response.status,
      type: response.headers.get('Content-Type') ?? '',
      text: await response.text()
    }
  } catch {
    throw new ApiFailure('gone')
  }
}

/** What an answer that is not the one asked for tells. */
function failure({ ok, status, text }: Answer): ApiFailure {
  const json = parsed(text)
  if (!ok && json) return new ApiFailure('refused', status, reason(json))
  if (ok || status === notFound || status === misdirected) return new ApiFailure('gone', status)
  return new ApiFailure('refused', status, text || undefined)
}

/** The object that `text` is as JSON, as every answer of the API but a report's file is one. */
function parsed(text: string): object | undefined {
  try {
    const json: unknown = JSON.parse(text)
    return typeof json === 'object' && json !== null ? json : undefined
  } catch {
    return undefined
  }
}

function reason(json: object): string | undefined {
  return 'why' in json && typeof json.why === 'string' ? json.why : undefined
}
