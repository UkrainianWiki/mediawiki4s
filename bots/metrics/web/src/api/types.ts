/*
 * The answers of the bot's API, field for field as `Api.scala` of `bots/metrics/ui` writes them. A
 * field that may be `null` always is there. `samples.test.ts` compares them with what Scala wrote.
 */

/** A whole number that may be too large for JavaScript: beyond 2^53 it comes as its digits. */
export type Long = number | string

/** The files a project may have, in the order of the bot. */
export const roles = [
  'register',
  'programmes',
  'directions',
  'targets',
  'rules',
  'not-people'
] as const
export type Role = (typeof roles)[number]

/** What a problem may be about: a file of the project, one of the report's folder, a list of
 * accounts that the register names, a table of the published reports or of the budget, or another
 * file. */
export const problemRoles = [...roles, 'report', 'names', 'published', 'budget', 'other'] as const
export type ProblemRole = (typeof problemRoles)[number]

export const runStates = ['idle', 'counting', 'stopping', 'writing', 'ended'] as const
export type RunState = (typeof runStates)[number]

/** How a count ended. */
export const runEnds = [
  'done',
  'incomplete',
  'refused',
  'decisions-differ',
  'no-history',
  'no-replicas',
  'stopped',
  'failed',
  'held',
  'nothing-counted'
] as const
export type RunEnd = (typeof runEnds)[number]

export const activityStates = [
  'waiting',
  'reading',
  'counting',
  'listed',
  'counted',
  'failed',
  'put-off',
  'skipped'
] as const
export type ActivityState = (typeof activityStates)[number]

/** The stages of a count, in their order; a count leaves out those it has no work for. */
export const runStages = [
  'download',
  'counting',
  'later',
  'writing'
] as const
export type RunStage = (typeof runStages)[number]

/** In what a stage tells how far it is: the activities done, or the part done of a hundred. */
export const progressUnits = ['activities', 'percent'] as const
export type ProgressUnit = (typeof progressUnits)[number]

/** What is done for an activity, in the order it is begun. */
export const activitySteps = [
  'lists',
  'files',
  'beginnings',
  'edits',
  'tagged',
  'accounts',
  'sources'
] as const
export type ActivityStep = (typeof activitySteps)[number]

export const activityStepStates = ['waiting', 'doing', 'done'] as const
export type ActivityStepState = (typeof activityStepStates)[number]

/** The details of what a count is doing. */
export const stepKinds = [
  'user-pages',
  'files',
  'download',
  'count',
  'later-edits'
] as const
export type StepKind = (typeof stepKinds)[number]

/** `ready`, or `old` for one without a `report.json` of its year that can be read. */
export const reportStates = ['ready', 'old'] as const
export type ReportState = (typeof reportStates)[number]

/** The files of a report that can be fetched, those that name no account. */
export const reportFiles = [
  'report.wiki',
  'totals.tsv',
  'activity-figures.tsv',
  'retention.tsv',
  'notes.txt'
] as const
export type ReportFile = (typeof reportFiles)[number]

/** What a report is counted from: the files by their roles, `accounts` all the register's lists of
 * accounts together, and the settings. */
export const inputs = [
  'register',
  'accounts',
  'rules',
  'not-people',
  'programmes',
  'directions',
  'targets',
  'decisions',
  'zone',
  'language'
] as const
export type Input = (typeof inputs)[number]

/** What stands beside a figure that is not a plain count, or beside an activity. `waiting`, beside
 * `incomplete`, only in the report of a count that runs: something of the figure is to be counted
 * yet, while without it what is missing is so for good. */
export const marks = ['incomplete', 'waiting', 'so-far', 'at-least', 'at-most', 'see-notes'] as const
export type Mark = (typeof marks)[number]

/**
 * What a report lacks: nothing; something that a new count may lack too (`gaps`); or something that
 * failed or was skipped, so that a new count may give it.
 */
export const completeness = ['complete', 'gaps', 'count-again'] as const
export type Completeness = (typeof completeness)[number]

/** What was at fault when something was not counted: a wiki, or something else; or that a person
 * skipped it or that it is still to be counted, which is no fault. */
export const failures = ['wiki', 'other', 'skipped', 'waiting'] as const
export type Failure = (typeof failures)[number]

/** The metrics that an account of an activity may count as. */
export const peopleCountAs = ['new_editors', 'returning_editors', 'non_editors'] as const
export type PeopleCountAs = (typeof peopleCountAs)[number]

/** The rules by which the values compared may differ on an account; `named` is that of an editor
 * whom the register names, on whom there is no verdict. */
export const decisionRules = ['photo-person', 'new', 'improved', 'tagged', 'named'] as const
export type DecisionRule = (typeof decisionRules)[number]

/** What a person says of an account, whatever the rule says. */
export const verdicts = ['count', 'leave-out'] as const
export type Verdict = (typeof verdicts)[number]

/** Why a request was not done. */
export interface Refusal {
  why: string
}

export interface Settings {
  /** The time zone of the register's days, such as `Europe/Paris`. */
  zone: string
  /** The language of the report, not of the page. */
  language: string
  links: Links
}

/** The addresses that the page links to, as they were typed: look at each before it makes a link. */
export interface Links {
  /** That of the grant request. */
  grant: string | null
  /** Those of the published reports, by year. */
  reports: Record<string, string>
}

export interface FileView {
  role: Role
  file: string
  there: boolean
}

export interface ProjectView {
  name: string
  settings: Settings
  /** The languages a report can be in. */
  languages: string[]
  files: FileView[]
  /** The years that can be counted. */
  years: number[]
  /** The years that have a report. */
  reports: number[]
  /** Why no count can be started, when none can. */
  cannotCount: string | null
  /** Why the project's file of settings holds none, when it does not. */
  settingsProblem: string | null
  /** Whether the counts read the edit history files from a folder, and so download none. */
  fromFolder: boolean
}

export interface TableRow {
  /** Its line in the file, from 1. */
  line: Long
  /** A cell for each column of the table. */
  cells: string[]
}

export interface DocumentView {
  role: Role
  file: string
  columns: string[]
  rows: TableRow[]
}

/** A list of names. It holds accounts. */
export interface NamesView {
  file: string
  text: string
}

export interface ProblemView {
  role: ProblemRole
  /** The file's name; of a list of accounts the name by which `getNames` takes it. */
  file: string
  /** Where a file of a report lies in the project's folder; `null` for any other file. */
  folder: string | null
  /** `null` for a problem of the whole file. */
  line: Long | null
  column: string | null
  message: string
}

/** Files that a count does not use until those of `missing` are there too. */
export interface NotUsedView {
  files: string[]
  missing: string[]
}

export interface CheckView {
  problems: ProblemView[]
  /** Whether a table of an earlier count was kept aside and none is in its place. */
  keptAside: boolean
  /** `null` when every file that is there is used. */
  notUsed: NotUsedView | null
  /** The years that a count can be compared with the targets of, ascending. */
  targetYears: number[]
}

/** How far a count has got. */
export interface ProgressView {
  /** One of `stages`, those that this count has. */
  stage: RunStage
  /** So much `of` the stage is done, in its `unit`; the activities are those of the year. */
  done: number
  of: number
  /** How many of the activities a person skipped; they are not among those done. */
  skipped: number
  /** How many activities still have lists to read for who edited later, which can be left out. */
  cohorts: number
  unit: ProgressUnit
  /** Of the whole count; 100 only once the report is written. */
  percent: number
  /** An estimate; `null` while nothing supports one. */
  secondsLeft: number | null
  /** Whether that is only the least that it can be. */
  atLeast: boolean
  stages: RunStage[]
  /** The pass over the edit history of some wikis that is being made; `null` without one. */
  pass: { wikis: string[]; percent: number } | null
}

export interface ActivityStepView {
  step: ActivityStep
  done: number
  /** `null` while it is not known how many there are. */
  of: number | null
  state: ActivityStepState
  /** At which of its rows, or wikis, it is; `null` for one alone, and once `of` is known. */
  rows: { at: number; of: number } | null
  /** An estimate for one that takes long; `null` while nothing supports one. */
  secondsLeft: number | null
}

export interface StepView {
  kind: StepKind
  file: string | null
  /** The bytes of a download, when the site tells them. */
  size: Long | null
}

/** Where a programme stands in the affiliate's report. */
export interface ProgrammePlace {
  id: string
  name: string
  /** The direction's id; two directions may have one name. */
  direction: string
  directionName: string
  section: string | null
}

/** How much the lists of an activity have, before any of it is counted. */
export interface ListedSizes {
  articles: number
  files: number
  signedUp: number
  /** The people whom the lists name as editors. */
  named: number
  /** Of a contest's page; `null` without one, or where it does not tell. */
  objects: Long | null
  /** Whose edits are still to be looked for. */
  hashtags: string[]
  /** The wikis whose proofread pages are still to be looked for. */
  proofread: string[]
  /** Whether there were lists to read and all were empty. */
  nothing: boolean
}

export interface RunActivity {
  id: string
  name: string
  /** The id of its programme. */
  programme: string
  state: ActivityState
  why: string | null
  /** There with `why`. */
  failure: Failure | null
  /** Told only of a count with the edit history files. */
  listed: ListedSizes | null
  /** Those of the report, once the activity is counted. */
  figures: FigureData[] | null
  /** Of its figures, as in the report. */
  marks: Mark[]
  /** There while its lists are read or it is counted. */
  steps: ActivityStepView[]
  /** The id of the activity that has to be done before this one, which waits; `null` when unknown. */
  waitsFor: string | null
  /**
   * The edit history that one whose lists are read waits for: `percent` of it is read, `null` before
   * its turn comes; `null` for one that waits for none.
   */
  history: { wikis: string[]; percent: number | null } | null
}

export interface RunView {
  state: RunState
  year: number | null
  /** An instant, such as `2025-06-01T12:00:00Z`. */
  startedAt: string | null
  /** `null` before the stages are known, and once the count has ended. */
  progress: ProgressView | null
  step: StepView | null
  activities: RunActivity[]
  /** In the order of the report; empty for a count without the affiliate's files. */
  programmes: ProgrammePlace[]
  ended: RunEnd | null
  /** Whether its report is in the year's folder; it may lack what failed or was skipped. */
  written: boolean
  /** What went otherwise than asked, and the folder that the history files are from, if one. */
  messages: string[]
  /** Where the history files are from, in English; `null` while none is read. */
  historyFrom: string | null
  /** Whether it goes on only once a person continues or skips the activities that were put off. */
  waits: boolean
  /** How much the report has that the bot holds in memory, not saved; `null` without one. */
  held: PartView | null
  /** The number of the report of what is counted so far, another each time it is made; `null` while
   * there is none. */
  live: number | null
  /** Whether that report could not be made the last time, of which `messages` has the reason. */
  liveFailed: boolean
}

/** How many of the year's activities a report has. */
export interface PartView {
  counted: number
  of: number
}

export interface FigureData {
  /** The metric's id, as `files` or `pages_created:wikipedia`, or a measure of the register's own. */
  metric: string
  /** `null` when it is not known, which is not 0. */
  value: Long | null
  marks: Mark[]
}

export interface ActivityData {
  id: string
  name: string
  programme: string
  /** The first and the last day counted, as `2025-01-31`. */
  start: string
  end: string
  /** The activity that this one is a part of. */
  within: string | null
  wikis: string[]
  /** Without those that its rows do not ask for. They have no marks: `marks` are the activity's. */
  figures: FigureData[]
  /** The part of the figures that was typed, by the metric's id. */
  typed: { [metric: string]: Long | undefined }
  marks: Mark[]
  /** Sentences in English. One may hold an address: of the revision that a contest's objects are
   * read from. */
  notes: string[]
}

export interface NotCountedData {
  id: string
  name: string
  /** `null` for one that had not begun. */
  why: string | null
  /** There when `why` is the name of a failure. */
  failure: Failure | null
  /** What it is a part of, and its programme: only in the report of a part of the activities. */
  within?: string | null
  programme?: string | null
}

/** An activity with days in the year that counts whole in another. */
export interface ElsewhereData {
  id: string
  name: string
  year: number
}

/** How many of a programme's figure count in the year's totals under other programmes. */
export interface UnderOthersData {
  n: Long
  /** The names of these. */
  programmes: string[]
}

/** A figure of all that a programme has, also by the parts of activities in other programmes. */
export interface InAllData {
  figure: FigureData
  /** The exact count, for a metric of people. */
  exact: FigureData | null
  underOthers: UnderOthersData | null
}

export interface TargetData {
  /** The year it was set for; `null` in a report written before this was told. */
  year: number | null
  /** A metric's id, or `pages:{project}` of the pages created and improved together, which only a
   * target has. */
  metric: string
  /** `null` for a target of the whole year. */
  programme: string | null
  target: Long
  /** The id of the way in which `reached` was counted. For a programme it is of all that the
   * programme has, unless the report's programmes have no `inAll`. */
  basis: string
  reached: FigureData
  /** The exact count, for a metric of people. */
  exact: FigureData | null
  /** The share reached; `null` when it is not known, and for a target of 0. */
  percent: Long | null
  underOthers: UnderOthersData | null
}

/** A metric of people for the whole year, counted in three ways. */
export interface PeopleData {
  metric: string
  sum: FigureData
  method: FigureData
  exact: FigureData
}

export interface ProgrammeData {
  id: string
  name: string
  /** The direction's id; `null` in a report written before this was told. */
  direction: string | null
  section: string | null
  overlap: string
  /** Those that the direction is made of, without what counts under other programmes. */
  figures: FigureData[]
  /** `null` in a report written before this was told. */
  inAll: InAllData[] | null
}

/** A direction, the names of its programmes, and its coefficients as decimals. */
export interface DirectionData {
  id: string
  name: string
  programmes: string[]
  people: string
  organisers: string
  partnerships: string
  partnershipsTo: string
  figures: FigureData[]
}

/** What another value of a rule, `compare`, would give for an activity. */
export interface ComparisonData {
  activity: string
  rule: string
  value: string
  compare: string
  byValue: number
  byCompare: number
}

export interface RuleData {
  /** An activity or a programme; empty for all. */
  scope: string
  rule: string
  value: string
  builtIn: boolean
}

export interface YearData {
  /** The day of the year on which it was counted; `null` when that was in another year. */
  day: number | null
  days: number
  targets: TargetData[]
  people: PeopleData[]
  programmes: ProgrammeData[]
  directions: DirectionData[]
  /** The organisers, the partnerships, the pages, the files and the objects of contests. */
  content: FigureData[]
  marks: Mark[]
  notes: string[]
}

/** `report.json`, as `ReportData.scala` of `bots/metrics/core` writes it. */
export interface ReportData {
  format: number
  year: number
  /** An instant, as is `oldestAnswer`. */
  countedOn: string
  oldestAnswer: string | null
  /** Whether kept answers of any age were used. */
  keptAnswers: boolean
  /** Whether one of them was more than a day old at the count. */
  oldAnswers: boolean
  completeness: Completeness
  /** Whether the count might use the edit history files. */
  historyAllowed: boolean
  /** The version of the edit history files, when they were read. */
  historyVersion: string | null
  /** A hash of each input, the settings, and as `targets-of` the other year whose targets were
   * chosen. */
  from: { [K in Input | 'targets-of']?: string }
  activities: ActivityData[]
  notCounted: NotCountedData[]
  elsewhere: ElsewhereData[]
  /** The activities whose editors could not be followed. */
  notFollowed: NotCountedData[]
  comparisons: ComparisonData[]
  rules: RuleData[]
  /** `null` for a count without the programmes and the directions. */
  whole: YearData | null
}

export interface ReportView {
  state: ReportState
  /** There when `state` is `ready`. */
  report: ReportData | null
  /** What is not as it was counted. */
  changed: Input[]
  /** Those that `getReportFile` gives now. */
  files: ReportFile[]
  /** The files changed after the report was counted, which may say something else. */
  newer: (ReportFile | 'people.tsv')[]
  /** The targets that are reached whatever is still counted. */
  certain: ReachedTarget[]
  /** `null` without `report`. */
  lacks: LacksView | null
  /** By the ids of the programmes the metrics whose figure by the affiliate's method is an estimate;
   * the others are plain sums. */
  estimated: { [programme: string]: string[] | undefined }
}

/** What a report lacks. */
export interface LacksView {
  /** Of the activities that had begun. */
  part: PartView
  /** Whether a person left something out. */
  partial: boolean
  /** Whether something failed. */
  failed: boolean
  /** Whether a person left out who edited later, for an activity that is counted all the same. */
  laterEdits: boolean
}

/** A target that is reached, by its metric and, unless it is of the whole year, its programme. */
export interface ReachedTarget {
  metric: string
  programme: string | null
}

/** The report of what a count that runs has counted so far. */
export interface LiveReportView {
  /** That of `RunView.live`, or a later one. */
  number: number
  /** It has no files. */
  report: ReportView
}

/** The partial report of the last count, which the bot holds in memory. */
export interface HeldReportView {
  /** It has no files. */
  report: ReportView
  /** How much the year's report in its folder has; `null` when that cannot be read. */
  existing: PartView | null
}

export interface PersonView {
  account: string
  countsAs: PeopleCountAs
}

/** Whom an activity counted. It holds accounts. */
export interface PeopleView {
  activity: string
  people: PersonView[]
}

/** What may be found of an account, `works` its files or articles. */
export const foundKinds = [
  'registered',
  'registered-unknown',
  'registered-long-ago',
  'registered-elsewhere',
  'unified',
  'unified-unknown',
  'edited',
  'not-edited',
  'edited-unknown',
  'works'
] as const
export type FoundKind = (typeof foundKinds)[number]

export interface FoundView {
  kind: FoundKind
  /** The day it is about, as `2025-01-31`; `null` for a kind without one. */
  date: string | null
  /** The names of the first files or articles, as one text. */
  works: string
  /** How many others there are. */
  more: number
}

/** What two values of a rule say of an account: `byValue` and `byCompare` whether each counts it. */
export interface ComparedView {
  value: string
  compare: string
  byValue: boolean
  byCompare: boolean
  /** What the bot wrote of it, in English. */
  detail: string
  /** The same as data; empty when that text tells something else. */
  found: FoundView[]
}

/** The kinds of the lists that name editors, in the register's words. */
export const listSources = ['people-category', 'people-page', 'accounts'] as const
export type ListSource = (typeof listSources)[number]

/** A list that names editors: a category or a page of `wiki`, or a file, which has none. */
export interface EditorList {
  source: ListSource
  name: string
  wiki: string
}

/** An account on which a person decides, for one rule of one activity. It holds an account. */
export interface CardView {
  activity: string
  /** `null` when nothing that can be read tells it. */
  activityName: string | null
  /** Its id; empty when nothing tells it. */
  programme: string
  /** The wikis to look at the account's edits on, as `uk.wikipedia`; maybe none. */
  wikis: string[]
  rule: DecisionRule
  account: string
  /** Every value compared; empty for a decision that meets no difference now. */
  compared: ComparedView[]
  verdict: Verdict | null
  /** Empty for none. */
  reason: string
  /** Whether there can be a verdict; there can always be a reason. */
  canDecide: boolean
  /** Those that may name the account as an editor, for the rule `named` alone. */
  lists: EditorList[]
}

/** The differences and decisions of a year's report. It holds accounts. */
export interface DecisionsView {
  /** That of the file read, which `putDecision` gives back; empty when none was read. */
  version: string
  /** Those with a difference first, then those without. */
  cards: CardView[]
  /** The cards with a difference that wait for a verdict. */
  undecided: number
  /** Whether the decisions are not those that the report was counted with. */
  notInFigures: boolean
  /** Whether the file holds what a save does not keep: comments, columns or rows of one's own. */
  hasMore: boolean
  /** Whether a value is compared in the year, also when the rules cannot be read. */
  compares: boolean
  /** Whether there is no table but one of an earlier count, for `restoreDecisions`. */
  keptAside: boolean
  /** Why the file cannot be read; there are then no cards. */
  problems: ProblemView[]
}

/** How many decisions wait, naming nobody; `null` without a report or a table that can be read. */
export interface UndecidedView {
  undecided: number | null
}

/** What a person says on one card of the table's `version`; neither a verdict nor a reason takes
 * the decision away. */
export interface DecisionRequest {
  version: string
  activity: string
  rule: DecisionRule
  account: string
  verdict: Verdict | null
  reason: string
}

/** What was reached, or what was meant to be. */
export const publishedParts = [
  'result',
  'target'
] as const
export type PublishedPart = (typeof publishedParts)[number]

/** What a published figure is of; `rows` is the sum of a direction's rows before its coefficient. */
export const publishedLevels = [
  'year',
  'direction',
  'programme',
  'rows'
] as const
export type PublishedLevel = (typeof publishedLevels)[number]

/** A page of a wiki, or a tab of a spreadsheet. */
export const publishedSourceKinds = [
  'page',
  'tab'
] as const
export type PublishedSourceKind = (typeof publishedSourceKinds)[number]

/** Why a published report cannot be read: the project's links have no address of it, or one that is
 * no page of a Wikimedia wiki, or the User-Agent is set without an operator contact. */
export const cannotReadPublished = [
  'no-address',
  'not-wikimedia',
  'no-contact'
] as const
export type CannotReadPublished = (typeof cannotReadPublished)[number]

/** What was found; `FindingKind` of `Finding.scala` tells of each. */
export const findingKinds = [
  'rows-left-out',
  'rows-taken-away',
  'sum-differs',
  'coefficient',
  'page-and-sheet',
  'people-parts',
  'counted',
  'only-published',
  'only-counted',
  'target-differs',
  'target-sum'
] as const
export type FindingKind = (typeof findingKinds)[number]

/** What the names of a finding are: rows or directions as published, ids of metrics, or names of the
 * project's programmes. */
export const findingNames = [
  'published',
  'metrics',
  'ours'
] as const
export type FindingNames = (typeof findingNames)[number]

/** What is said of a finding; `Remark` of `Finding.scala` tells of each. */
export const remarkKinds = [
  'several',
  'takes-away',
  'taken-for',
  'nowhere-else',
  'coefficients',
  'rounding',
  'under-others',
  'once-in-year',
  'bounded',
  'see-notes',
  'in-other-years',
  'target-alone',
  'not-compared'
] as const
export type RemarkKind = (typeof remarkKinds)[number]

/** Why something was not read; `Reason` of `NotRead.scala` has the English texts. */
export const notReadReasons = [
  'no-answer',
  'not-now',
  'gone',
  'not-public',
  'too-big',
  'not-workbook',
  'other-host',
  'too-late',
  'too-many-tabs',
  'too-many-spreadsheets',
  'no-tab',
  'no-year-in-name',
  'several-results',
  'several-targets',
  'other-results',
  'other-targets',
  'empty-results',
  'empty-targets',
  'tab-not-had',
  'no-programmes',
  'no-results',
  'no-targets',
  'other-years',
  'no-table',
  'several-tables',
  'wide-table',
  'unknown-cells',
  'loose-text',
  'no-column',
  'large-sheet',
  'like-results',
  'like-plan',
  'many-formulas',
  'many-comments',
  'several-names',
  'second-table',
  'same-meaning',
  'wide-heading',
  'column-not-counted',
  'column-unknown',
  'short-row',
  'nameless',
  'several-rows',
  'no-total-row',
  'row-not-counted',
  'row-unknown',
  'merged',
  'not-whole',
  'not-amount',
  'no-value',
  'own-formula',
  'by-order',
  'several-in-direction',
  'like-total',
  'total-of-other-year',
  'no-grand-total',
  'several-grand-totals',
  'no-total',
  'which-direction',
  'no-rows',
  'no-beginning',
  'other-totals',
  'formulas-unread',
  'others-rows'
] as const
export type NotReadReason = (typeof notReadReasons)[number]

/** What a reading came to. */
export const readStates = [
  'saved',
  'asks',
  'failed'
] as const
export type ReadState = (typeof readStates)[number]

/** Why a person is asked before a reading is kept: the table that is there was edited, or the results
 * or the targets by programme would be gone, or the file of the names is to be corrected first. */
export const readAsks = [
  'edited',
  'fewer',
  'names'
] as const
export type ReadAsk = (typeof readAsks)[number]

/** The document that a reading failed with. */
export const readDocuments = [
  'page',
  'workbook'
] as const
export type ReadDocument = (typeof readDocuments)[number]

/** Why a reading failed, beside `notReadReasons`; the values are the title of the page, or the forms. */
export const readReasons = [
  'other-year',
  'unknown-form',
  'several-forms'
] as const
export type ReadReason = (typeof readReasons)[number]

export interface PublishedSourceView {
  kind: PublishedSourceKind
  /** The title of the page, or the name of the tab. */
  name: string
  /** Where a browser shows it; `null` for a tab of a workbook of the project's folder. */
  address: string | null
  /** The name of the form that read it. */
  form: string
  /** Of a page alone, as is `savedAt`, an instant. */
  revision: Long | null
  savedAt: string | null
}

export interface PublishedReadingView {
  /** An instant. */
  readAt: string
  /** The file that was read in place of the sheets. */
  workbook: string | null
  sources: PublishedSourceView[]
}

/** Something that was not read, or is to be known of what was. */
export interface NotReadView {
  place: string
  reason: NotReadReason
  /** Those of the reason's text, `$1` the first. */
  values: string[]
  /** The same in English. */
  text: string
}

/** What a published total is made of: the rows that it adds and those that it takes away. */
export interface PublishedSumView {
  rows: string[]
  without: string[]
  /** Its coefficient. */
  times: number | null
  roundedTo: number | null
}

export interface PublishedFigureView {
  /** The same in each reading of the report. */
  id: string
  part: PublishedPart
  level: PublishedLevel
  /** As published; empty for the year. */
  name: string
  direction: string | null
  metric: string
  figure: Long
  /** The table and the row, or a cell as `2025 Results!B2`. */
  place: string
  comment: string | null
  sum: PublishedSumView | null
  /** The ids of the project's programmes that it is of, or that of the direction; empty for none of
   * the project's, and `null` for a name that is not paired and for the year. */
  ours: string[] | null
}

export interface NamedFigure {
  name: string
  figure: Long
}

/** What is to be said of a finding; a field that its kind has not is `null`, or empty. */
export interface RemarkView {
  kind: RemarkKind
  /** Rows of the report for `takes-away`, metrics for `taken-for`, the project's programmes for
   * `under-others` and activities for `in-other-years`. */
  names: string[]
  n: Long | null
  /** With `ours` the coefficients, or what is rounded to. */
  published: number | null
  ours: number | null
  metric: string | null
  mark: Mark | null
}

export interface PublishedFindingView {
  /** With both figures it is what an explanation gives back; two findings may have one key. */
  key: string
  kind: FindingKind
  part: PublishedPart
  level: PublishedLevel
  name: string | null
  direction: string | null
  metric: string | null
  published: Long | null
  /** What `published` is compared with, whatever that is for the kind. */
  counted: Long | null
  namesAre: FindingNames
  names: NamedFigure[]
  place: string | null
  comments: string[]
  small: boolean
  remarks: RemarkView[]
  /** The ids of the published figures that it is of; none for what only the count has. */
  figures: string[]
}

/** A finding that a person explained. */
export interface ExplainedView {
  finding: PublishedFindingView
  reason: string
}

/** The published name of a programme, in a published direction or, for `null`, in any. */
export interface PublishedNameView {
  name: string
  direction: string | null
}

export interface PublishedNameLists {
  programmes: PublishedNameView[]
  directions: string[]
}

/** Names whose pairs were dropped, or are to be. */
export interface DroppedView extends PublishedNameLists {
  /** The other years for whose published report one of the pairs held too. */
  otherYears: number[]
}

/** A name that a person paired, with none of the project's when there is no id. */
export interface PairView extends PublishedNameView {
  programmes: string[]
  /** The other years in whose published report the pair holds, and which lose it when it is taken
   * back. */
  otherYears: number[]
}

/** The same for the name of a direction, which has one id at most. */
export interface DirectionPairView {
  name: string
  directions: string[]
  otherYears: number[]
}

/** The project's own programmes and directions. */
export interface OursView {
  programmes: { id: string; name: string; direction: string }[]
  directions: { id: string; name: string }[]
}

export interface PublishedNamesView {
  /** That of the file, which `putPair` gives back. */
  version: string
  /** Whether a pair can be saved: not in a file that does not read or has columns of its own. */
  canSave: boolean
  unpaired: PublishedNameLists
  /** What a person said, of any name that holds for the year. */
  paired: { programmes: PairView[]; directions: DirectionPairView[] }
  /** The names paired with what the project has no more. */
  gone: PublishedNameLists
  ours: OursView
}

/** What the project has of a year's published report. It names no account. */
export interface PublishedView {
  year: number
  /** As the project's links have it. */
  address: string | null
  cannotRead: CannotReadPublished | null
  /** The file that is read in place of the sheets; it may be gone, and is then not in `workbooks`. */
  workbook: string | null
  workbooks: string[]
  /** `null` when nothing was read, or when that cannot be told. */
  reading: PublishedReadingView | null
  /** Whether the table of the figures is not as the bot wrote it. */
  edited: boolean
  /** `null` when it is not known. Then nothing is found of what a sheet has, but for a table that
   * was `edited` since: `findings` has what was found in it as it was read, and still is. */
  notRead: NotReadView[] | null
  figures: PublishedFigureView[]
  /** That of their table, which `putPair` gives back. */
  figuresVersion: string
  /** Whether the year's report has figures with which these are compared. */
  compared: boolean
  findings: PublishedFindingView[]
  /** Those that `findings` lacks since a person explained them. */
  explained: ExplainedView[]
  /** That of the file, which `putExplained` gives back. */
  explainedVersion: string
  names: PublishedNamesView
  problems: ProblemView[]
}

/** The answer to `keepPublished`. */
export interface KeptView extends PublishedView {
  /** The names whose pairs were dropped by the keeping, also of pairs made since the reading. */
  dropped: DroppedView
}

/** A figure that a reading changed: `before` is `null` for a new one, `now` for one that is gone. */
export interface FigureChangeView {
  id: string
  part: PublishedPart
  level: PublishedLevel
  name: string
  direction: string | null
  metric: string
  before: Long | null
  now: Long | null
}

export interface ReadProblemView {
  of: ReadDocument
  reason: NotReadReason | ReadReason
  values: string[]
  /** The same in English. */
  text: string
}

export interface ReadAnswer {
  state: ReadState
  /** What `keepPublished` gives back; `null` unless it `asks`. */
  read: string | null
  asks: ReadAsk[]
  /** `null` without a table that reads to compare with. */
  changes: FigureChangeView[] | null
  /** How many other figures stand elsewhere, or have another comment or formula. */
  others: number
  /** The names whose pair does not hold for the new figures. */
  dropped: DroppedView
  /** There when it `failed`. */
  problem: ReadProblemView | null
}

/** Pairs a name with programmes: with none of the project's for an empty list; `null` takes the pair
 * back, by the `direction` that `paired` has. */
export interface PairRequest {
  version: string
  /** The `figuresVersion` by which a person chose. */
  figures: string
  name: string
  direction: string | null
  programmes: string[] | null
}

/** The same of a direction, with one id at most. */
export interface DirectionPairRequest {
  version: string
  figures: string
  name: string
  directions: string[] | null
}

/** A finding by its key and both figures. */
export type FindingRef = Pick<PublishedFindingView, 'key' | 'published' | 'counted'>

/** Explains findings, all with one reason; an empty reason takes that back. */
export interface ExplainRequest {
  version: string
  findings: FindingRef[]
  reason: string
}

/** A sum of money as its digits, `1234.50`: a number of JavaScript is not exact. */
export type Amount = string

/** A day, `2026-01-31`. */
export type Day = string

/** The sums of a line that a workbook gives. */
export const budgetFills = ['requested', 'granted', 'reported'] as const
export type BudgetFills = (typeof budgetFills)[number]

/** Where a line's name or sum was read; `typed` is what a person wrote. */
export const budgetSourceKinds = ['address', 'file', 'typed'] as const
export type BudgetSourceKind = (typeof budgetSourceKinds)[number]

/** What two sums do not go together; `BudgetCheck` of `BudgetView.scala` tells of each. */
export const budgetChecks = [
  'parts-differ',
  'total-differs',
  'published-differs',
  'spent-differs',
  'over-budget'
] as const
export type BudgetCheck = (typeof budgetChecks)[number]

/** Why the total of the published report's page was not compared with a fund's. */
export const pageNotCompared = [
  'no-fund',
  'several-funds',
  'nothing-reported',
  'not-in-full'
] as const
export type PageNotCompared = (typeof pageNotCompared)[number]

/** The pages of an affiliate that link to spreadsheets: of the grant request and of the report. */
export const linkedFrom = ['grant', 'report'] as const
export type LinkedFrom = (typeof linkedFrom)[number]

/** Why what was reported was not compared with what was spent. */
export const spentNotCompared = [
  'year-not-over',
  'not-read',
  'unused',
  /** No table has a row of the fund and year, so what was spent is not known. */
  'no-rows',
  /** The tables begin after the first month. */
  'not-from-the-start',
  /** The tables do not reach the last month. */
  'not-to-the-end'
] as const
export type SpentNotCompared = (typeof spentNotCompared)[number]

/** Why rows of a table of expenses are not counted. */
export const unusedReasons = [
  'no-fund',
  'no-date',
  'in-future',
  'outside-fund',
  'no-year',
  'no-line',
  'lost-zero',
  'unknown-line',
  'line-gone',
  'lines-differ',
  'sums-differ',
  'no-amount',
  'no-currency',
  'no-rate'
] as const
export type UnusedReason = (typeof unusedReasons)[number]

/** The columns of a table of expenses, by their names in `ExpenseColumns`. */
export const expenseColumns = [
  'date',
  'amount',
  'received',
  'line',
  'currency',
  'inFund',
  'fund',
  'year',
  'payee',
  'purpose',
  'taxNumber',
  'document',
  'ownAccount',
  'otherAccount'
] as const
export type ExpenseColumn = (typeof expenseColumns)[number]

/** What only a person can tell of a column. */
export const expenseQuestions = ['day-or-month', 'turned-dates', 'thousands', 'negative'] as const
export type ExpenseQuestion = (typeof expenseQuestions)[number]

/** Why a table of expenses gives nothing. */
export const expenseProblems = [
  'no-file',
  'changing',
  'not-table',
  'too-big',
  'too-many-rows',
  'not-text',
  'quotes',
  'big-workbook',
  'not-opened',
  'no-sheet',
  'which-sheet',
  'no-table',
  'which-separator',
  'which-row',
  'no-row',
  'payment-row',
  'columns-again',
  'no-heading',
  'heading-twice',
  'unanswered',
  /** The register does not read, which may name the file as a list of accounts. */
  'not-looked-at'
] as const
export type ExpenseProblem = (typeof expenseProblems)[number]

/** Why no file is offered as a table of expenses. */
export const expenseFilesProblems = ['register-not-read'] as const
export type ExpenseFilesProblem = (typeof expenseFilesProblems)[number]

/** What a person should know of a table that was read. */
export const expenseNotes = [
  'windows-1251',
  'marks-as-written',
  'other-forms',
  'not-read',
  'unknown-currency',
  'amount-above',
  'unknown-sign',
  'marks-in-fund',
  'aside',
  /** Rows on line 2.1 of a file that cannot tell whether 2.10 was typed, which is a line too. */
  'maybe-lost-zero',
  /** Nothing of a payment stands in the chosen columns: headings alone, or others are to be chosen. */
  'no-payments',
  /** All that has a sum was read as received, as by a wrong answer on the minus. */
  'only-received',
  'mostly-received',
  /**
   * The column that tells the fund by its heading has several, or one beside rows without any, and
   * while no column is chosen as the fund all rows count on the table's one fund.
   */
  'several-funds'
] as const
export type ExpenseNote = (typeof expenseNotes)[number]

/** What parts the cells of a `.csv` file. */
export const separators = ['semicolon', 'comma', 'tab'] as const
export type Separator = (typeof separators)[number]

/** How a table tells money paid from money received. */
export const paymentKinds = ['positive', 'negative', 'own-column'] as const
export type PaymentKind = (typeof paymentKinds)[number]

/** How dates are read that are written as text. */
export const dateOrders = ['day-first', 'month-first'] as const
export type DateOrder = (typeof dateOrders)[number]

/** Whether a spreadsheet program changed the day and the month of its own dates about. */
export const trueDateKinds = ['right', 'turned'] as const
export type TrueDateKind = (typeof trueDateKinds)[number]

/** What parts the cents. */
export const decimals = ['point', 'comma'] as const
export type Decimal = (typeof decimals)[number]

/** What a spreadsheet program made of a line’s number. */
export const changedNumberKinds = ['lost-zero', 'date'] as const
export type ChangedNumberKind = (typeof changedNumberKinds)[number]

/** Why a workbook cannot be kept, beside a `NotReadReason`. */
export const budgetProblemReasons = [
  'other-currency',
  'other-year',
  'several-sheets',
  'no-such-sheet',
  'no-such-fund',
  'unknown-form'
] as const
export type BudgetProblemReason = (typeof budgetProblemReasons)[number]

export interface BudgetFundView {
  /** `null` for one that a workbook proposes. */
  id: string | null
  name: string
  currency: string
  first: Day
  last: Day
  /** Whether it is looked at year by year. */
  byYear: boolean
}

export interface BudgetSourceView {
  id: string
  kind: BudgetSourceKind
  /** The address or the file's name; `null` for `typed`. */
  where: string | null
  sheet: string | null
  readOn: Day
  fills: BudgetFills | null
  /** Whether anybody may see it. */
  published: boolean
}

export interface BudgetSumView {
  amount: Amount
  /** The ids of its sources, or of those of the lines under it that make it up. */
  sources: string[]
  published: boolean
  /** Some line's sum is not known. */
  atLeast: boolean
}

/** What a line pays for, by ids: programmes, or all of a direction. */
export interface PaysForView {
  programmes: string[]
  direction: string | null
  /** It is said of a line above, not of this one. */
  inherited: boolean
}

export interface SpentView {
  amount: Amount
  /** Some payments are not counted, a table did not read, or the tables begin late. */
  atLeast: boolean
}

/** Less than nothing where more was spent than there was. */
export interface LeftView {
  amount: Amount
  /** It is at most this where what was spent is at least what is known. */
  atMost: boolean
}

export interface MonthView {
  /** `2026-03`. */
  month: string
  amount: Amount
}

/** Money moved between two lines, by their keys. All of it is given back to remove it. */
export interface MoveView {
  /** Its place in the file. */
  at: number
  date: Day
  from: string
  to: string
  amount: Amount
  reason: string
  /** Its day is none of the fund's, which may be a slip. */
  outsideFund: boolean
}

export interface BudgetLineView {
  key: string
  number: string | null
  name: string
  /** The id of the source of the name. */
  nameFrom: string
  namePublished: boolean
  requested: BudgetSumView | null
  granted: BudgetSumView | null
  /** Of the line and of those under it; `null` also where nothing was moved in the fund. */
  moved: Amount | null
  /** `null` where it is not known, never for nothing spent. */
  spent: SpentView | null
  left: LeftView | null
  reported: BudgetSumView | null
  /** More was used than there was. */
  over: boolean
  /** What was spent by month, in their order. */
  months: MonthView[]
  /** Those from the line itself and to it. */
  /** They make what was `spent`, and are at least that where it is. */
  categories: CategorySumView[]
  moves: MoveView[]
  pays: PaysForView | null
  /** The id of an activity. */
  activity: string | null
  /** It has no source: never show it as published. */
  note: string | null
  under: BudgetLineView[]
}

export interface BudgetTotalView {
  /** It is the workbook's own, not what the lines make. */
  own: boolean
  requested: BudgetSumView | null
  granted: BudgetSumView | null
  moved: Amount | null
  spent: SpentView | null
  left: LeftView | null
  reported: BudgetSumView | null
  note: string | null
  /** They make what was `spent`. */
  categories: CategorySumView[]
}

/** Two sums that do not go together. `key`, `sum` and `other` are given back to explain it. */
export interface BudgetFindingView {
  key: string
  check: BudgetCheck
  /** The key of a line; `null` for the whole fund. */
  line: string | null
  column: BudgetFills
  sum: Amount
  other: Amount
  /** The other is at least what is given. */
  atLeast: boolean
}

export interface BudgetExplainedView {
  finding: BudgetFindingView
  reason: string
}

/** The budget of a fund in the year. */
export interface FundInYearView {
  /** The id of the fund. */
  fund: string
  /** `null` for a fund that is not looked at by year. */
  year: number | null
  lines: BudgetLineView[]
  total: BudgetTotalView
  /** Those that nobody explained. */
  findings: BudgetFindingView[]
  explained: BudgetExplainedView[]
  notCompared: PageNotCompared | null
  /** The last day that the tables of expenses have of the fund's year; without one nothing is known
   * of what was spent. It may be after the year: a payment of its budget made later.
   */
  until: Day | null
  /** The first day of the fund in the year that these tables cover, whatever fund their first rows
   * are of. `null` also where they all end before that day, though there is an `until`; and it may be
   * after the year too.
   */
  since: Day | null
  /** They begin after the fund's first month in the year, so what was spent is at least that. */
  beginLate: boolean
  /** Payments on its lines that another table may have too, so that less may have been spent. */
  maybeTwice: number
  spentNotCompared: SpentNotCompared | null
}

/** The columns of a table of expenses by their headings, and what a person says of them. */
export interface ExpenseColumns {
  /** The row of the headings: 0 where there are none, `null` where the bot finds them. */
  head: number | null
  separator: Separator | null
  date: string
  amount: string
  /** `null` where nothing names the budget lines, as in a bank's statement. */
  line: string | null
  currency: string | null
  /** The amounts in the fund's currency. */
  inFund: string | null
  fund: string | null
  year: string | null
  payments: PaymentKind | null
  /** Only with the payments `own-column`. */
  received: string | null
  dates: DateOrder | null
  trueDates: TrueDateKind | null
  decimal: Decimal | null
  /**
   * The last six are those by which a payment is known. `PaymentsAnswer` alone tells what the first
   * four of them have, and no answer what the accounts are, which are only compared.
   */
  payee: string | null
  purpose: string | null
  taxNumber: string | null
  document: string | null
  /** The payer's own. */
  ownAccount: string | null
  /** The payee's. */
  otherAccount: string | null
}

/** A table that is chosen; every key has to be there. */
export interface ExpenseTableAsked {
  file: string
  sheet: string | null
  /** The id of a fund; `null` where a column tells it. */
  fund: string | null
  /** The table's own, for rows that tell no other. */
  currency: string | null
  /** The names of the tables in whose place it stands: the file, or `file / sheet`. */
  replaces: string[]
  columns: ExpenseColumns
}

export interface ExpenseQuestionView {
  question: ExpenseQuestion
  heading: string
  examples: string[]
}

export interface ExpenseProblemView {
  problem: ExpenseProblem
  /** Rows, sheets or headings. */
  values: string[]
  /** The same in English. */
  text: string
  /** What is to be answered first, by `unanswered` alone. */
  questions: ExpenseQuestionView[]
}

export interface ExpenseNoteView {
  note: ExpenseNote
  heading: string | null
  /** Of how many rows it is, with the numbers of the first. */
  rows: number
  first: number[]
  /** Marks of money. */
  marks: string[]
  /** How many funds the column has, rows without any as one more, by `several-funds` alone; else 0. */
  values: number
}

export interface ExpenseHeadingView {
  name: string
  proposal: ExpenseColumn | null
  examples: string[]
  questions: ExpenseQuestionView[]
}

/** `POST api/budget/expenses/headings`. */
export interface ExpenseHeadingsAnswer {
  problem: ExpenseProblemView | null
  /** By which the file was read; they go into `ExpenseColumns`. */
  head: number | null
  separator: Separator | null
  columns: ExpenseHeadingView[]
  /** `several-funds` alone, also of a column proposed as the fund: for when a person leaves it out. */
  notes: ExpenseNoteView[]
}

export interface ExpenseTableView {
  /** By which `replaces` of another names it. */
  name: string
  asked: ExpenseTableAsked
  problem: ExpenseProblemView | null
  rows: number
  /** Those counted on lines, and those of money paid that are not, or not whole. */
  onLines: number
  notOnLines: number
  /** The days that it reaches; `null` where it is `replaced` or has no day until today. */
  first: Day | null
  last: Day | null
  /** Another stands in its place: none of its rows is counted. */
  replaced: boolean
  /** Rows that add up others, which are left out. */
  totals: number
  /** Rows counted by a rate, since they have a 0 in the fund's currency. */
  zeroInFund: number
  /** Its rows that are equal to another one of it. */
  again: number
  /** The other tables that have rows of it, by their names, the one with the most first. */
  overlaps: { table: string; rows: number }[]
  /** The tables that are left out, and are counted again once this one is taken away. */
  countAgain: string[]
  notes: ExpenseNoteView[]
}

export interface ExpenseTablesView {
  /** The tables' own version, which `ExpenseTablesRequest` gives back. */
  version: string
  /** The files of the folder that can be chosen, none where `filesProblem` tells why. */
  files: string[]
  filesProblem: ExpenseFilesProblem | null
  /** Tables of older programs, `.xls` and `.dbf`, to be saved as `.xlsx` or `.csv` first. */
  toSaveAgain: string[]
  chosen: ExpenseTableView[]
  /** Why the settings name none, in English. */
  problem: string | null
}

export interface TallyView {
  rows: number
  sums: { currency: string; amount: Amount }[]
  /** How many of the rows have no sum that is known. */
  unsummed: number
}

/** Rows that are not counted. */
export interface UnusedView {
  /** `null` where it is not known, as the year. */
  fund: string | null
  year: number | null
  reason: UnusedReason
  /** Whether a line, chosen by a person, is what they lack. */
  needsLine: boolean
  paid: TallyView
  received: TallyView
}

/** A way in which the tables name a line that is not known, to be paired. */
export interface WrittenWayView {
  fund: string
  year: number | null
  written: string
  rows: TallyView
  first: Day
  last: Day
  changed: ChangedNumberView | null
  /** Keys of lines, none where none is alike; `null` where they were not looked for. */
  likely: string[] | null
}

export interface ChangedNumberView {
  kind: ChangedNumberKind
  /** What the number may have been. */
  numbers: string[]
  /** The same in English, with what helps. */
  text: string
}

/** Rows of a fund that may stand in two tables, or again in one, whose name is then both. */
export interface RepeatedView {
  fund: string
  table: string
  other: string
  counted: boolean
  rows: number
}

/** All rows of the year that are not counted: while something was `paid` among them, what was spent is
 * at least what is known.
 */
export interface UncountedView {
  paid: TallyView
  received: TallyView
}

/** A rate that payments lack, as a `RateView` would have it. */
export interface RateNeededView {
  currency: string
  local: string
  /** Of all its months. */
  rows: number
  /** `2026-03`, with how many payments of it need one. */
  months: { month: string; rows: number }[]
}

/** Payments that stand in both tables for certain: they are counted once. */
export interface JoinedView {
  table: string
  other: string
  payments: number
}

/** What was spent of a `category` by its key; `null` for the payments without one. */
export interface CategorySumView {
  category: string | null
  amount: Amount
}

/** What was spent of all funds of a currency in the year, by category. */
export interface CategoryTotalsView {
  currency: string
  /** Their ids. */
  funds: string[]
  sums: CategorySumView[]
  atLeast: boolean
}

export interface CategoryView {
  key: string
  name: string
  /** How many of all years and tables a person put in it. */
  payments: number
}

/** The project's categories of payments. */
export interface CategoriesView {
  /** That of their file, empty without one; `CategoriesRequest` gives it back. */
  version: string
  /** In the order of the list. */
  all: CategoryView[]
  /** Keys that payments have and the list lacks. */
  unknown: { key: string; payments: number }[]
  /** Lists to begin with, one a language, with the same keys; empty once the project has one. */
  offered: { language: string; categories: { key: string; name: string }[] }[]
}

/** What was spent of all funds in the year, in local money as it was paid. */
export interface AllSpentView {
  currency: string | null
  /** `null` where no row is in it, as without a currency. */
  sum: Amount | null
  rows: number
  /** Those that are not in the sum. */
  others: TallyView
  /** The ids of the funds that have a line in the year and of whose spending no table tells. */
  missingFunds: string[]
  /** Also with a missing fund. */
  atLeast: boolean
}

/** One of a `currency` is `rate` of the `local` one. */
export interface RateView {
  currency: string
  local: string
  /** `2026-03` or `2026`. */
  period: string
  rate: Amount
}

/** A rate that a workbook has: a person keeps it, never the bot by itself. */
export interface ProposedRateView {
  rate: RateView
  /** The address or the file's name. */
  where: string
  sheet: string
}

export interface LinePairView {
  fund: string
  year: number | null
  written: string
  key: string
  /** The budget has no such line any more. */
  gone: boolean
}

/** What the page of the year's published report tells of the money spent, as it was last read. */
export interface PageMoneyView {
  /** Not certain where it is `null`, as the total: `notRead` tells why. */
  currency: string | null
  total: Amount | null
  notRead: NotReadView[]
}

export interface OurActivity {
  id: string
  name: string
}

/** `GET api/budget/{year}`, and what each change of the budget is answered with. */
export interface BudgetAnswer {
  year: number
  /** That of the eight files of the budget together; a save gives it back. */
  version: string
  canSave: boolean
  /** All of the project's. */
  funds: BudgetFundView[]
  /** Those with a day in the year. */
  shown: FundInYearView[]
  sources: BudgetSourceView[]
  /** The version that `BudgetExplainRequest` gives back. */
  explainedVersion: string
  /** `null` when nothing is known of the page's money. */
  page: PageMoneyView | null
  ours: OursView
  activities: OurActivity[]
  /** The workbooks of the folder that can be read. */
  files: string[]
  problems: ProblemView[]
  tables: ExpenseTablesView
  unused: UnusedView[]
  /** These all together. */
  uncounted: UncountedView
  /** The most money first. */
  ways: WrittenWayView[]
  repeated: RepeatedView[]
  /** `null` where no table that was read has a row of the year. */
  allSpent: AllSpentView | null
  /** All of the project's. */
  rates: RateView[]
  /** Those that payments of the year lack. */
  ratesNeeded: RateNeededView[]
  /** Those of the workbooks kept since the bot began, for a year without one. */
  proposedRates: ProposedRateView[]
  pairs: LinePairView[]
  /** What was chosen for single payments, which `PaymentsAnswer` tells. */
  payments: PaymentSumsView
  /** Of all years. */
  joined: JoinedView[]
  categories: CategoriesView
  /** One for each currency of the funds, never two together. */
  byCategory: CategoryTotalsView[]
}

/** What the budget tells of the choices for payments, by sums and numbers alone. */
export interface PaymentSumsView {
  /** That of the file of the choices, which `PaymentsRequest` gives back. */
  version: string
  /** What was not paid from a grant in the year; `null` where there is nothing of it. */
  noGrant: { paid: TallyView; received: TallyView } | null
  /** Choices of all years that count nowhere: their payment is in no table. */
  withoutPayment: number
  /** More or fewer payments are equal to theirs now, so that a person is asked again. */
  otherNumber: number
  /** Their line is gone from the budget. */
  gone: number
}

/** A line of a fund; the year is `null` for a fund that is not looked at by year. */
export interface LineAt {
  fund: string
  year: number | null
  key: string
}

/**
 * What a person chose for a payment or a part of it: a line, or `noGrant`, or neither, which leaves
 * it where its table has it and needs a category.
 */
export interface ChosenPart {
  fund: string | null
  year: number | null
  key: string | null
  noGrant: boolean
  /** The key of a category. */
  category: string | null
  /** With the payment's sign; `null` for the whole payment. */
  part: Amount | null
}

/** By what a payment is named: which it is, `nth`, `of` the equal ones, the first 1. */
export interface PaymentName {
  day: Day
  amount: Amount
  currency: string
  document: string
  nth: number
  of: number
}

/** Where a payment, or a part of it, stands now: one of the last three is there. */
export interface PlacedPartView {
  amount: Amount | null
  /** The key of its category, which the project's list may lack. */
  category: string | null
  line: LineAt | null
  /** The line that a person or its table names for it, also where it is not counted there. */
  named: LineAt | null
  noGrant: boolean
  /** Why it is not counted. */
  reason: UnusedReason | null
  /** Whether a line, chosen by a person, is what it lacks. */
  needsLine: boolean
}

/** A row of a table, paid positive and received negative. */
export interface PaymentView {
  table: string
  row: number
  day: Day | null
  amount: Amount | null
  currency: string | null
  document: string
  /** `null`, as `of`, where nobody can choose, since the day or the money is not known. */
  nth: number | null
  of: number | null
  payee: string
  purpose: string
  /** How the table names its line. */
  written: string
  /** The rows of other tables that are the same payment. A choice is for all of them. */
  others: { table: string; row: number; written: string }[]
  /** Other tables that may have the same payment, which is then counted again there. */
  maybeIn: string[]
  parts: PlacedPartView[]
  /** `null` where nobody chose. */
  choice: ChosenPart[] | null
  /** The likeliest first; nothing counts there until a person takes one. */
  suggested: LineAt[]
  /** The same of categories, by their keys. */
  suggestedCategories: string[]
  /** What has to be told before anybody can choose: something exactly where `nth` is `null`. */
  lacks: PaymentLack[]
}

export type PaymentLack = 'day' | 'amount' | 'currency'

/** What payments come to, apart from money that was received. */
export interface PaidSumsView {
  paid: TallyView
  received: TallyView
}

/**
 * `GET api/budget/payments/{year}`: the one answer that tells whom somebody paid. It is asked for
 * only while its screen is open, and nothing of it is kept.
 */
export interface PaymentsAnswer {
  year: number
  /** That of the file of the choices, empty without one; a save gives it back. */
  version: string
  canSave: boolean
  problems: ProblemView[]
  /** A table with a problem may have its payments all the same, without whom they were paid to. */
  tables: { name: string; problem: ExpenseProblemView | null }[]
  /**
   * Those of the year's days and lines, and all that its `unused` counts, which may be of another
   * year's days. The newest first, those without a day last.
   */
  payments: PaymentView[]
  /** The choices of the year that count nowhere; they can only be taken back. */
  unused: (PaymentName & { choice: ChosenPart[] })[]
}

export interface BudgetProblemView {
  reason: BudgetProblemReason | NotReadReason
  /** Those of the reason's text: currencies, days, or names of sheets, funds or forms. */
  values: string[]
  /** The same in English. */
  text: string
}

/** A line with its own sums alone, and what is said of itself and not of a line above. */
export interface PreviewLineView {
  key: string
  /** The key of the line above. */
  under: string | null
  total: boolean
  number: string | null
  name: string
  requested: Amount | null
  granted: Amount | null
  reported: Amount | null
  pays: PaysForView | null
  activity: string | null
  note: string | null
}

export interface ChangedLineView {
  before: PreviewLineView
  now: PreviewLineView
}

/** A line that was found under another name, at which a person has to look. */
export interface RewordedLineView {
  line: PreviewLineView
  /** Its name in the workbook. */
  name: string
}

/** A line of which a report's budgeted sum is not the one kept as granted. */
export interface GrantedDiffersView {
  line: PreviewLineView
  budgeted: Amount
}

/** `POST api/budget/read`: what a workbook would change. Nothing is written yet. */
export interface BudgetPreviewAnswer {
  /** The id by which it is kept; `null` when it cannot be, for the `problem`. */
  read: string | null
  problem: BudgetProblemView | null
  /** The name of the workbook's form, in English. */
  form: string | null
  sheet: string | null
  /** `fund` is a proposal, which a person may correct. */
  newFund: boolean
  /** The currency of a proposal is empty where the workbook does not tell it. */
  fund: BudgetFundView | null
  /** The fund of the sheet that this is of, and the others that can be asked for. */
  fundInSheet: string | null
  otherFunds: string[]
  /** The workbook's; `null` where it does not tell it. One of it is `rate` of `local`. */
  currency: string | null
  local: string | null
  rate: Amount | null
  /** The workbook's own totals of what it fills. */
  totals: { of: BudgetFills; sum: Amount }[]
  added: PreviewLineView[]
  changed: ChangedLineView[]
  /** Of how many other lines nothing changes but that what they have is public now. */
  sourcesOnly: number
  /** They go with what a person said of them, `pays`, `activity` and `note`. */
  gone: PreviewLineView[]
  /** Those of `gone` that are kept all the same, since moves or pairs name them. */
  staying: { key: string; moves: number; pairs: number; payments: number }[]
  reworded: RewordedLineView[]
  /** The budgeted sums of a report were left out; `grantedDiffers` has those that differ. */
  leavesGranted: boolean
  grantedDiffers: GrantedDiffersView[]
  /** How many revenues were read, which are not kept. */
  revenues: number
  notRead: NotReadView[]
  /** What else is to be known, in English. */
  notes: string[]
  /** The workbook's, where the project has none for the year. */
  proposedRate: ProposedRateView | null
}

export interface OfferedSheetView {
  address: string
  /** The document's own, where the site told it. */
  title: string | null
  /** Those of the links. */
  names: string[]
  from: LinkedFrom[]
  tabs: string[]
  /** Why the tabs are not known. */
  problem: BudgetProblemView | null
}

/** `POST api/budget/offered`. */
export interface BudgetOfferedAnswer {
  sheets: OfferedSheetView[]
  /** The place is one of `linkedFrom`, or in a page. */
  notRead: NotReadView[]
}

/** Asks for the workbook of a `file` of the folder, or of the `address` of a public spreadsheet. */
export type BudgetReadRequest = ({ file: string } | { address: string }) & {
  sheet?: string | null
  year: number
  /** The id of a fund; `null` for a new one. */
  fund: string | null
  fundInSheet?: string | null
  fills: BudgetFills
}

/** `fund` for a new one alone, as the person has it. */
export interface BudgetKeepRequest {
  read: string
  fund?: Omit<BudgetFundView, 'id'> | null
}

/** Says what a line pays for: `programmes`, none of them for nothing, or a `direction`. */
export type BudgetLineRequest = ({ programmes: string[] } | { direction: string }) & {
  version: string
  /** The year that is shown, also for a fund that is not looked at by year. */
  year: number
  activity: string | null
  note: string | null
}

/** Puts these funds in place of the project's; a new one has no id. */
export interface BudgetFundsRequest {
  version: string
  year: number
  funds: BudgetFundView[]
}

/** Explains findings, all with one reason; an empty one takes that back. */
export interface BudgetExplainRequest {
  version: string
  year: number
  findings: Pick<BudgetFindingView, 'key' | 'sum' | 'other'>[]
  reason: string
}

/** Asks for the columns of a table; every key has to be there. */
export interface ExpenseHeadingsRequest {
  file: string
  sheet: string | null
  /** The row of the headings, 0 for none, where a person tells it. */
  head: number | null
  separator: Separator | null
}

/** Puts these tables in place of those chosen. */
export interface ExpenseTablesRequest {
  /** That of `ExpenseTablesView`, not the budget's. */
  version: string
  year: number
  tables: ExpenseTableAsked[]
}

/** Pairs what the accounting writes with lines, `null` to take a pair back; the others stay. */
export interface LinePairsRequest {
  version: string
  year: number
  fund: string
  pairs: { written: string; key: string | null }[]
}

/**
 * `PUT api/budget/payments`: what was chosen for these payments, all or none; the others stay. No
 * `parts` takes a choice back. One field more, such as a payee, and it is refused.
 */
export interface PaymentsRequest {
  /** That of `PaymentsAnswer` or `PaymentSumsView`, not the budget's. */
  version: string
  year: number
  payments: (PaymentName & { parts: ChosenPart[] })[]
  /**
   * The language of the offered list that becomes the project's when a category is chosen before
   * there is one; `null` where no offered category is.
   */
  offered: string | null
}

/** `PUT api/budget/categories`: the whole list in its new order. */
export interface CategoriesRequest {
  /** That of `CategoriesView`, not the budget's. */
  version: string
  year: number
  /** A new one has no `key`; a list to begin with may take the offered keys. */
  categories: { key: string | null; name: string }[]
  /** Those that go though payments have them, each with the number of these; else it is refused. */
  removed: { key: string; payments: number }[]
}

/** Puts these rates in place of all of the project's. */
export interface RatesRequest {
  version: string
  year: number
  /** As they were typed. */
  rates: { currency: string; local: string; period: string; rate: string }[]
}

export interface MoveRequest extends Omit<MoveView, 'at' | 'outsideFund'> {
  version: string
  /** The year that is shown, also for a fund that is not looked at by year. */
  year: number
  fund: string
}

/** Takes back the move as `MoveView` has it. */
export interface MoveRemoval extends MoveRequest {
  at: number
}

/** What a line would have after a move: `granted` with all that was moved. */
export interface LineAfterView {
  granted: Amount | null
  left: LeftView | null
  over: boolean
}

/** `POST api/budget/moves/tried`, which takes a `MoveRequest`, also without a reason, and keeps nothing. */
export interface MoveTriedView {
  from: LineAfterView
  to: LineAfterView
}
