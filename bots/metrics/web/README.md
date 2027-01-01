# The metrics bot's page

The page that `metrics ui` serves: Vue 3 with [Wikimedia Codex](https://doc.wikimedia.org/codex/latest/), built by
Vite and written in TypeScript. It counts and checks nothing itself: it shows what the bot's JSON API answers
(`Api.scala` and `Handlers.scala` in `bots/metrics/ui`). [The design](../../../docs/superpowers/specs/2026-12-25-metrics-ui-design.md)
says why it is made so.

## Developing

Node 26 is needed, 26.12.1 or newer (`.node-version`). In this folder:

```bash
npm ci --ignore-scripts   # the packages of package-lock.json
npm run check             # the types, the templates included
npm test                  # the tests
npm run build             # the page, into dist/
```

`sbt botsMetricsCli/assembly` and `sbt "botsMetricsCli/run ui {the folder's whole path}"` install the
packages and build the page by themselves when a file here changed; nothing else in the build needs Node.

To see a change at once, start `metrics ui` on a project, copy the address that it prints, its token included, and give
it to Vite's server, which passes the API's requests on to the bot:

```bash
METRICS_UI='http://127.0.0.1:{port}/{token}/' npm run dev
```

The address holds for one start of the bot, so never write it in a file. Vite's page is open without a token to every
program on this computer: stop it when you are done.

## How it is kept

- `src/api/types.ts` has the API's answers field for field. `bots/metrics/ui`'s `ApiSamplesSpec` writes a sample of each
  into `src/api/samples` (with `METRICS_SAMPLES_WRITE=1`), and `samples.test.ts` reads them through the types, so a
  change on one side fails on the other. `words.json` does the same for the states, kinds and roles. A new state or
  kind must be added to the lists in `ApiSamplesSpec`: only a renamed or removed one fails by itself. The samples are
  not in the built page.
- The texts are in `src/i18n`, in MediaWiki's format: `en.json`, `uk.json` and `qqq.json`, which explains each text to
  translators. A new text goes in all three. `msg` gives plain text: never show it with `v-html`.
- What the page says of a measure is in one table, `metrics` in `src/parts/reportTexts.ts`: its name, its hint
  (`hint-…`) and what a grant's report form calls it. `MeasureInfo.vue` is the button that opens the hint, by
  the id of the measure alone (and in a cell of `ResultsTree.vue` also what else there is to its figure; how people were
  counted is told once below the table, by `Bases.vue`), and `MeasureName.vue` the name with that button. Check a hint against the engine before
  you change it: a wrong one is worse than none.
- The figures of a report are in one component, `ResultsTree.vue`, which `ResultsTabs.vue` shows with the columns of the
  tab that is open. `targetRows.ts` makes the rows and the columns from the report and sums nothing. A new tab is one
  more entry of the list `tabs` of `ResultsTabs.vue`. The open tabs are in the address (`src/state/address.ts`: `#results/pages`).
  While a count runs the rows keep the register's order, and those that say the same as before are the same objects
  (`src/state/shared.ts`), so that a new report every few seconds changes only what differs.
- The activities of a report and of a running count stand under the directions and their sections or programmes by one
  function, `groupsOf` (`src/parts/groups.ts`), so that every list has the same groups.
- All screens share one check of the files (`useCheck`) and one recount (`useRecount`). Until a person picks a year, which
  is then that of all screens, the first screen opens on a year of its own, and the results and the decisions on theirs (`useProject`).
- The report of a count that runs goes through the parts of a finished one. `useLive` asks for it only when its number
  changes and the screen is open on its year, never by a timer. The mark `waiting` tells the parts that something of a
  figure is still to be counted.
- The decisions are one state for all screens, `src/state/useDecisions.ts`, since the tab's name has their number. That
  number is a request of its own that names nobody (`getUndecided`); the names are asked for only while the tab is open. What a
  person typed or chose stands in `unsaved` until the bot has saved it, by the year and the card, so it outlives a
  new read of the cards, a refusal and another tab; the browser asks before a reload of the page, which would lose it. Reads and saves go one after another, each save with the version of the last answer.
  After 412 the cards are read anew, and what was refused waits for *Save again*: its card
  stands in one message above the filters, whatever they, the groups and the pages of 50 hide, and not below as well. As a card moves, who types goes on in its
  field and never on another card. Every count starts through
  `src/state/useStart.ts`: it waits for the saves (`settled`), checks the files, saves what was said meanwhile and lets nothing
  more be said until the start is answered (`whileHeld`), and does not start when a save was refused (told on every tab) or another year was chosen; *Recount* goes off only when one takes longer than a moment: a button that went off as a field is left would
  miss the click that left it. The screen is kept alive while another tab is open. Why somebody is asked is
  told in `src/parts/decisionTexts.ts`: a sentence for each rule, and for a new editor what each of the values says. What
  the bot found comes as data (`found`), so a new rule, value or kind of finding needs its text there.
  An account's name goes only into the page and into the link to its contributions.
- The budget is one state too, `src/state/useBudget.ts`, held in memory alone. It is asked for only while the tab
  "Budget" or "Results" is open, and nothing of it but the numbers of lines stands outside its own screen, nor
  in an address: the results are shown to others. A link in the results leads to `#budget`, and which line is meant stays in
  the state (`wanted`). The budget's screen always says "Internal: not for publishing". Its sums are texts of digits (`moneyText`), never numbers of JavaScript.
  What was typed and not saved outlives another tab or year. Each form remembers what the budget had when it was opened
  (`basis`): when that changed, it says so and saves only after a choice, and what was typed for a line that is gone
  stays in `BudgetLost.vue`. A reading that waits to be kept is replaced only once a person agreed and the next one was read.
  The browser asks before a reload that would lose any of it (`askBeforeLeaving`, as for the decisions).
- The money spent during a year is a part of that state, `src/state/spending.ts` (`budget.spending`): the form for a
  table of payments, the moves, the rates and the lines chosen for names, each kept by its own id until it is saved. Its
  parts are `SpendingPart.vue` above the funds, `LineSpending.vue` in an open line and `AllSpent.vue` below. No sum, check
  or reason is made here: what a move would leave is asked of the bot too (`tryMove`). What is told of payments in two tables is in `RepeatedPayments.vue` alone:
  those joined, which count once, and those that may be the same and count twice.
- Single payments are `src/state/payments.ts` (`budget.payments`), a list for each year in which it is open.
  `payments/{year}` names who was paid, so it is asked for only when a person opens the list, and goes from the memory
  when the list is closed: nothing of it is in an address, a title, the browser's storage or the text that tells
  of a save. The list stands in the place of the budget, which is only hidden, so that a person comes back to where they were.
  Each save has what the payment had when it was ticked or its form was opened. When only other payments were
  changed meanwhile it goes out again by itself; else the page tells which were, and nothing is saved over. The parts are `PaymentList.vue`,
  `PaymentRow.vue`, `PaymentForm.vue` (for one and for many), `SuggestedPayments.vue`, `CategoriesForm.vue`, and, for the totals,
  `CategoryTotals.vue` and `YearCategories.vue`. Fifty rows are drawn at a time. The one sum of the page is the rest of a
  payment that is being divided (`paymentSums.ts`, in whole numbers); the bot checks it again. What the ticked payments make comes from the bot (`TickedSums.vue`, `payments/sums`).
- `LineChoice.vue` takes a number or a name typed in full when it is left, and gives any other text as `loose`: a form
  that has one sends nothing while `loose` is not empty.
- A value that ends with a point ends its sentence too (`msg`): a day in Ukrainian does (`2026 р.`).
- The published report is one state too, `src/state/usePublished.ts`: a reading goes on while another tab or year
  is shown, what was typed or chosen and not saved outlives both, and each save has the version of the last answer.
  When no answer came, the state is read anew before the page says whether something was saved. `PublishedTab.vue`
  puts the tab together: `PublishedSource.vue` and `ReadingAnswer.vue` (where it was read, and what a reading came
  to), `PairNames.vue` with `NameRow.vue` and `NameChoice.vue` (the names to match), and `FindingCard.vue`. The bot
  tells single findings; `findingCards.ts` joins into one card those whose figures show that they have one cause,
  and a card is explained as a whole. A difference of the count goes with the rows that a total lacks only when its
  figure is seen to be made of that total (`findingSource.ts`), never by an equal number alone. Names are compared as
  the bot compares them (`publishedName.ts`): `publishedName.cases.json` is read by the tests of both. `publishedRows.ts` puts the published figures into the rows of
  `ResultsTree.vue`, and `names.ts` finds the likely matches, which are only offered, never chosen. The sentences
  are in `findingTexts.ts`: a new kind of finding, remark or reason of the bot needs its text there. A sentence
  says only what is known: an empty cell is "no number found in the report", not that the report has none.
- Codex shows arrows over tabs that fit once the page is scrolled past them, so `useShownTab` marks the tabs that do not
  fit and `App.vue` hides the arrows of the others.
- An address that a person typed makes a link only through `src/parts/links.ts`. The bot asks for the same form
  (`Links.scala`), and the sample `addresses.json` holds both to it; the page also asks the browser whether it can read
  the address.
- The chosen language is kept in the cookie `metrics-language`, not in the browser's storage: storage is kept for each
  port, and the bot takes another port at each start.
- The theme is chosen beside the language (`src/parts/PageChoices.vue`): light, dark or the same as the system.
  The choice is kept in the cookie `metrics-theme` and stands at the root as `data-theme`, which is not there
  for the system's (`src/theme.ts`). The colours of both are Codex's own, from `@wikimedia/codex-design-tokens`.
  Its sheet of the dark mode is for `:root` wherever it is loaded, so the build (`bundle/darkMode.ts`) makes it
  hold for the choice or, without one, for a dark system, and on the screen alone: what is printed is light.
  `public/assets/theme.js` puts a kept choice at the root before the page is painted first. It is a file that
  the build only copies, since a module would run too late.
- The bot sends the page with a policy (`Assets.scala`) that allows no request to another host, no script or style
  written in `index.html` and no `eval`. So templates are compiled by the build, and a style goes in a component's
  `<style>` or through a binding (`:style`).
- From Codex import only the components that are used. Styles of our own are for layout and have no colour but Codex's
  properties, without a value beside them: `var(--color-base)`. `styles.test.ts` fails for any other, since it would
  stay light in the dark.
- `licences.txt`, to which the foot of the page leads, is written by the build (`bundle/licences.ts`) from the
  installed packages whose code is in the page. Codex's file has the code of its own dependencies in it, which
  no module shows, so they are named by its `package.json`: a package that is built like that goes in the list
  `holdTheirDependencies`. Each package needs a file of its licence and an address (`repository` or
  `homepage`); one without the file needs a reason in `withoutFile`. A module that a plugin makes, which lies in
  no file, needs its package in `madeBy`. The build fails without them. Vite's server for developing has no such
  file.
- `dist/` is not committed. Its files lie in the folders in which the bot looks for its resources.

## Updating a package

`package.json` has exact versions, without `^` or `~`, and `package-lock.json` is committed.

1. Read what changed, then `npm install --ignore-scripts --save-exact {package}@{version}` (with `--save-dev` for one
   that only the build or the tests use).
2. `npm run check && npm test && npm run build`, and look at the page in both languages and both themes.
3. Remove the `funding` and `deprecated` fields that npm adds to `package-lock.json` for a new package: they name
   people, some with an address, and `npm ci` does not need them. `lock.test.ts` fails while one is there. Read a
   `deprecated` text first: it says why the package should be replaced.
4. Commit `package.json` and `package-lock.json` together.

`@wikimedia/codex`, `@wikimedia/codex-design-tokens` and `@wikimedia/codex-icons` go to the same version. TypeScript
stays at 6 until `vue-tsc` works with 7: version 3.4.4 looks for a file that TypeScript 7 does not have.
