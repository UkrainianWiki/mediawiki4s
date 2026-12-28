# The budget beside the activities: design

Status: approved by the owner on 2026-12-26. The sketch and the table of expenses as the source were approved on 2026-12-26. The owner, the same day: the program has internal and public access, internal access hides nothing, and what is public is planned later, apart from this design. The plan is `docs/superpowers/plans/2026-12-26-metrics-budget.md`. Steps 1 and 2 are built; where something was decided otherwise than approved, the text says what is built, and [the last section](#decided-while-building) lists it.

## Why

An affiliate asks for a grant by budget lines, is granted a sum, spends it through the year, moves money between lines, and reports. Today these numbers are in an application, a public workbook, an accounting program and a report, and nobody sees during the year what is left of a line, nor beside a result what it cost. The metrics page knows the directions, programmes and activities already; it shows the money beside them.

**Goals.** By budget line and year: requested, granted, moved, spent, left; reported for a year that is over; a way from a line to the activities it paid for and back; what does not add up between the sources, told.

**Not goals.** No bookkeeping: the bot enters no expense and writes to no accounting program. No forecast. No division of an expense or of working time between programmes. No cost for one article or person.

**What would make it a failure.** Anything of the budget leaving the person's computer unnoticed; two currencies or two grants added up unnoticed; an expense counted twice or left out in silence.

## Approaches

1. **A table of expenses** (chosen): a row an expense, exported from whatever program is in use. Works now, for any program; somebody exports it again to bring it up to date.
2. **The accounting program's API** directly: always current, but for one program, not in use yet, on a paid plan. It can be added later as another way to get the same rows.
3. **Totals typed by line and month**: least to build, most work for a person, errors unseen.

## The files

In `budget/` of the project's folder, TSV read as the other tables are, problems told by file and row.

| file | a row is | columns |
|---|---|---|
| `funds.tsv` | a grant, or the affiliate's own money | `id`, `name`, `currency`, `first_day`, `last_day`, `by_year` (`yes` for one looked at by calendar year, the main grant) |
| `lines.tsv` | a budget line | `fund`, `year` (empty when not `by_year`), `key`, `under`, `number`, `name`, `requested`, `granted`, `reported`, `programme`, `activity`, `note`, and where each came from: `name_from`, `requested_from`, `granted_from`, `reported_from` |
| `sources.tsv` | where sums were read | `id`, `kind` (`address`, `file`, `typed`), `where`, `sheet`, `read_on`, `fills` (`requested`, `granted` or `reported`; empty for what was typed) |
| `expense-lines.tsv` | how the accounting names a line | `fund`, `year`, `written`, `key` |
| `rates.tsv` | a rate | `currency`, `local`, `period` (`2026-03` or `2026`), `rate`: how much local money is one of `currency` (12.5) |
| `moves.tsv` | money moved | `date`, `fund`, `year`, `from`, `to`, `amount`, `reason` |
| `categories.tsv` | what payments are for | `key`, `name` |
| `payments.tsv` | a payment, or a part of one, that a person put on a line or in a category | `day`, `amount`, `currency`, `document`, `nth`, `fund`, `year`, `key`, `no_grant`, `category`, `part` |
| `explained.tsv` | what a person said of a finding | `year`, `finding`, `sum`, `other`, `reason`: it holds while both sums stay the same |

`expense-lines.tsv`, `rates.tsv`, `moves.tsv`, `categories.tsv` and `payments.tsv` come with step 2.

All sums of `lines.tsv` are in the fund's currency. Empty is not known, `0` is nothing; a zero with a note shows the note.

**A line's place.** Real budgets use one number for two lines and misnumber some. So a line is known by its `key` (made by the bot, unique in a fund and year) and stands `under` another; `number` is only shown and used to find it. The tree is read from the workbook's own sums (what a line's formula adds up), and only without formulas from the numbers, compared part by part: `2.1` holds `2.1.3`, never `2.10`. One key is kept
for every fund and year: `total`, the workbook's own total.

## Access

Internal access is on one's own computer first, and later on a hosted page behind a login. Nothing of a login is built now, but three things keep the way open: every request for the budget is under `api/budget/` and nothing of it is in any other answer, so that one gate on the server can close it; the page itself holds no figure before it asks; and the files are reached through `ProjectFolder` alone, which a hosted store can replace. Who may sign in is for the design of the hosted page. Without that login the budget is never served beyond the person's own computer.

This design is of **internal** access alone: the page on one's own computer shows everything as the files have it, pay by role or person included, since who opens it has the files. The project's folder is internal as a whole and never published. **There is no copying of the budget as a table for a wiki, and nothing of `budget/` goes into `report.wiki`, `report.json` or any
other file of a report**, for now; the screen says "Internal: not for publishing". The hosted page and its login are a design of their own.

**Published or not.** Every name and sum keeps its source. One rule, the owner's, for the hosted page later: **what was read at a public address, a spreadsheet's too, is published and may be shown to anybody; everything else is shown only after signing in.** A sum that the bot makes is published when all its parts are. There are no other rules of hiding: nothing published is hidden, whatever it is about. An equal sum or name read at a public address takes that address as its source in place of a file or of what was typed, never the other way. An open line tells its source: "Published: sheet “…”, read on …" or "From your file". This version
hides nothing.

## Reading a workbook

The page offers the spreadsheets that the project's grant and report pages link to, found at a press of the button, each with its tabs; a person may give another public address or a file of the folder instead. The workbook reader of the published report is used, extended by whether a cell is a date. Three forms, found by their headings: a **plan** (item, unit, number of units, price, total, notes; revenues above expenses) and an **expense report** (budgeted, spent, balance, in the fund's currency and the local one), and the **template of the Wikimedia funds for conferences and small grants** (expense type, details, units, price, total; a tab for the application, which fills `requested`, or `granted`, and one for the final report, which fills `reported`; lines without numbers, under their expense type).

- One sheet may hold several funds, one below another, each with its currency and rate in its heading: each is a fund of its own, read by itself and matched or added by the person.
- Columns in the fund's currency are read; the local ones are compared with them by the rate while the workbook is read, and what differs is told in the preview; they are not kept. The preview shows the rate. With step 2 it goes to `rates.tsv` for the year when there is none.
- A plan fills `granted`, or `requested`, as the person says. A grant over several years may be asked for twice, in the first proposal for all its years and again for the year: `requested` is the later one, and the earlier total stands in the note of `total`. An expense report fills `reported`; its budgeted column fills `granted` only in a fund and year where no workbook of the grant and no person gave any, so that the column is always of one source; else it is left out, and the two are compared.
- An old year left in a title is a small note; the first cell may also hold remarks instead of a title. Colours are not read.
- The preview shows what is new, changed and gone against the file. Lines are matched by name and the parent's name, never by number alone. A line of the same year whose name was reworded is matched when it is the only one left in its place with its number, and the budgeted sums are the same, or both are nothing and the names alike; the preview shows such lines apart. `programme`, `activity`, moves and pairs stay with a matched line. A new line takes over the `programme` of the line of the same name in the year before, and never its `activity`, which is of one year. A line that is gone stays until the person agrees, and always while a move or pair names it. The person agrees to the whole preview or to none of it. Nothing is written before the person presses "Keep".

## Expenses

One table or several, each named once with its sheet, its fund (or the column that tells it) and its columns: date and amount are needed; a line, currency, an amount in the fund's currency and a budget year may be there, and four by which a person knows a payment (see "Payments without a line"). Kept in `project.json`. Other columns are not read. `.tsv`, `.csv`, `.xlsx`; read again when the file changes, never copied.

- **Dates and numbers**: `2026-03-31`, `31.03.2026` and a workbook's dates are read; a column that could be read in two ways (`03/04/2026`, `1.234`) is asked about once, with an example; of a column whose values are not shown with a made-up one, said to be so.
- **The year** is the budget year of the row, else that of the date.
- **The line** is found by `expense-lines.tsv`, else by a number or name that only one line has. What fits two lines, or none, is asked about once for each way it is written.
- **Money**: the row's own amount in the fund's currency; else by the month's rate; else the year's; else not converted.
- **Not in `spent`, and told beside it**: how many rows and their sum, by reason: no line, no date or amount read, outside the fund's days, no rate. A minus is a refund.
- **Twice**: a table named twice is refused. Rows of two tables are one payment, counted once, when the day, the amount with its sign, the currency, the document's number, the payer's own account and the payee's account are all there and equal; the page tells how many payments are in both. A number without a digit but 0 is none, and an account of more than 15 digits that a spreadsheet keeps as a number, so not whole, is none. Equal rows of one table are payments of their own, so of two such rows in one table and three in another three are counted. The joined payment has its line, category and choice as one; where the tables write different lines for it and nobody chose, it is told (`lines-differ`) and counted on neither; where several reasons keep it from a line, the one that a person can put right first is told, whatever the order of the tables; where they have it in two funds or years, what was spent of every fund that it may be of is "at least". Its sum in the fund's currency is what a table has, whichever does, else by the rate; two different ones are told (`sums-differ`) and not counted. Where any of the six is missing nothing is joined: when two tables of a fund share days, the page tells how many of the other rows are equal in date, sum and line, and counts them all until the person says that one table takes the place of the other.

## Payments without a line

A bank's statement names no budget line. A person puts each payment on a line, once; newer statements ask only about new payments.

- **The line column is not needed** for a table. A row with a line written is placed as any other; a person's choice for the payment comes before what is written, with its fund and budget year.
- **Six more columns** may be chosen: the payee, the purpose, the payee's tax number, the document's number, the payer's own account and the payee's. The accounts are compared in memory, to know one payment in two tables, and no answer at all has them. They are proposed by their headings alone; no example, question, note, refusal or log line has a value of them. The settings keep the headings. The column of the payee, the purpose, the tax number or an account, chosen as such or known by its heading, is refused as any other column too, since the values of the others are kept or shown; the document's may have no heading that tells of people or accounts.
- **The choices** are in `payments.tsv`, which a person may edit. `amount` has the sign that it has after the table's settings, paid positive and received negative, so that a statement with one signed column and one with two know the same payment as the same. `document` is empty without such a column. A payment is on the line of `fund`, `year` and `key`; `no_grant` is `yes` for one that is not from a grant; with neither its line stays the table's, and the row says its `category` alone, which it then must have. `part` is empty for the whole payment; several rows with a `part` divide one, and must make its amount.
- **Never kept, nor written anywhere: the payee, the purpose, an account.**
- **A payment is known again** by day, amount, currency and document, whichever table it stands in, so that overlapping and newer exports, short or long, keep the choices. A document of digits is compared without the zeros before it, which a spreadsheet takes away. Payments equal in all four in one table are told apart by their order, and only while their number is the one that was there when the choice was made: `nth` is `2 of 3`, and empty for a payment like which there is no other. Payments whose accounts tell that they are different are numbered together over all tables, in the order of these accounts, which is made in memory: a choice for one never moves the other, nor goes over to it with another order of the tables. Else the choice is not used, and the person is asked again. Two equal ones in different tables that are not known to be one payment (see "Twice") take the same choice and stay told as standing twice: as counted twice where any part is on a line, and as not counted where none is, also when they are not from a grant.
- **A choice that counts nowhere** stays in the file and is told by number: its payment is in no table given, or has another number of equal ones now. One whose line is gone is told too, and its payment is not counted. What was said of two equal payments is dropped once a person chooses for the three there are, but only when every chosen table was read.
- **A statement is of no fund for certain**: a person may put its payments on a line of any. While one of them is on none, what was spent is "at least" for every fund that has its day, unless the row itself tells its fund; while such a table does not read, for every fund. While any table does not read, it is so too for the fund and year of a choice whose payment is in no table.
- **From which day to which the spending of a fund is known**, by one rule: a table tells of a fund and year only by a payment of them, the budget year for a fund that is looked at by year, and else that of the day.
  - The fund's own tables do, whose rows are of it by what they or their table tell; and a table of other funds by evidence, which is a payment that a person put from it on a line of the fund, where no table of the fund's own that tells of the year has a day in it. A payment that stands in two tables is evidence of both.
  - The tables with a column for the fund that name budget lines too are one accounting, and a bank's statement with such a column is no part of it: where one has a row of the fund all are its own, and where one tells of a year all do, since such an export without a payment of the fund says that nothing was spent in its days.
  - Where no table tells of the year, the fund's own tables tell that it is missing: one that begins after the year that its beginning is not known, one that ends before its last month that the rest is not.
  - By these tables alone the fund is known since the first day that they have, of whatever fund that row is, and until its last payment of the year in them: in one that begins after the year's last day only where no other has one. What was reported is compared only where they begin by the first month and both that payment and the tables that begin by the last day reach the last month.
  - What was spent is "at least" where these tables begin after the first month. The sum of all funds, and that by category, show no days: they are "at least" also where the tables end before the last month of a year that is over, and where a fund has a line in the year, with a sum requested or granted, and no table has a payment of it there, also while the year runs: one of another year tells nothing of this one. A payment is of the budget year in which it counts, which another table that has it may tell, or a person who put it on a line. The answer names these funds beside the sum (`missingFunds`), so that the page can say of which fund nothing is known. A fund without such a line is not missed.
- **The list of a year** has the payments of its days, those on its lines, and every one that the year's numbers tell as not counted: by the budget year, and in each year where the fund or the year is not known.
- **Not from a grant** is a choice of its own, out of the sums and out of "not placed yet", and told as a sum of its year.
- **The answer with single payments** (day, amount, currency, payee, purpose, what is written, the choice, a suggestion) is one request of its own, read from the files each time, asked for only while its screen is open, `no-store`. No other answer, refusal, log line or report has any of it. The budget's own answer is computed without reading the payees' columns at all.
- **The saving request** has no field for a payee or a purpose, and is refused with one field more than it knows: a hosted page may later read the statement in the browser and send the same request.
- **A suggestion** is the line of the latest payment to the same payee (by the tax number where the table gives it, else by the name) that a person put on a line whole, in the tables given; where the last three payments, each once in however many tables, were on several lines, all are offered. It is made in memory, and never counts until a person takes it, also not when many are taken at once.

### Categories

What a payment was for, whatever line it is on: prizes, postage. The owner approved them on 27 December 2026.

- **The list** is the project's, in `categories.tsv`, edited on the page. A payment has the `key`, so a new name changes no payment. A project without the file is offered prizes, souvenirs, travel, accommodation, food, printing, postage, services and bank fees, in the page's language and with the same keys in each; the file is made by the first save of a category or of the list, never by looking.
- **Each part of a payment has one, or none**: a payment for two things is divided, as between lines. A payment without one counts on its line, as "no category". A category does not put a payment on a line.
- **One in use** is removed only when the request says how many payments have it; else it is refused with that number. The payments keep the key, which is told as not in the list and still added up; no new category gets it, and it can be put back. A choice of a key that the list lacks is refused.
- **Totals** by category in each line, in the fund's total, and over the funds of one currency, never of two. With "no category" they make exactly what was spent, in cents too: what rounding leaves is in the largest. They are "at least" where the spent sum is.
- **Suggested** from the same payee's last payments, as the line is, and counted only once taken.
- **No text of a statement** is in any of it: a request has the key alone, and one that is no key is refused.

Limits: equal payments to two payees change places when a newer export without both accounts has the other order of rows, and may do so when the columns of the accounts are chosen only after a choice was made. An account of over 20 digits that a workbook keeps as a number has lost its last digits, and nothing tells it: two such accounts with the same beginning are one. A column headed as an account cannot be the line, though an accounting program may call the kind of an expense so: the refusal says to choose another column or to change the heading in the file. A statement without the document's number does not know the choices made with one, and the other way round: the person is asked again. A fund that went over within a year from its own table to the statement of another fund is never compared with what was reported, though all its payments are counted, and the sum of all funds of that year stays "at least": its own table ends in June, and nothing tells that from a missing second half. One that went the other way is told as beginning with its own table, in June, for the same reason. A column that tells the fund, in the statement, helps in both. A fund that is not looked at by year has all its time as one: with a table of its own in any year of it, no other fund's statement tells of the fund itself, though in the sum of all funds each year goes by itself. A statement is evidence by itself: one without a payment of the fund tells nothing of it, though another file of the same account has one. A table of the fund's own without a payment of the year tells nothing of it beside one that has: last year's export that runs into January does not cover January, and the year is told as beginning late where the next table begins in February. While a year runs, the sum of all funds is of what the tables have so far, each fund to its own last day, which is told with the fund alone. A gap between two tables that both tell of the year is not seen, and so not one between two exports with a column for the fund. Two accountings that have nothing to do with each other, each with a column for the fund, are taken for one: the days of the one then tell of the funds of the other. A fund's own row before its first day or after its last still tells the day until which it is known.

- **Money received on no line** may be a refund, and then what was spent is too high. It is told once, below the reasons why payments are not counted, with a button to the list of what was received, and not at the fund: a statement is of no fund for certain.
- **A statement that tells paid from received by a word in another column**, beside one sum without a sign, is read with what was received as payments. Nothing of it reads as received then, so the page does not warn.
- **A wrong answer on the minus** is told only where more rows read as received than as paid, by their number and not by their sums. An account that mostly receives has that warning though its answer is right.
- **One payment with two totals that have no word beside them** reads as a refund.
- **Payments in two tables that may be the same** are known only when the day, the sum with its currency, the fund and the line, or what the tables write for it, are equal in both. They are told in the list, at the table and at the fund; two of which one is on another line are not told at all. So a bank's statement and the accounting's report of the same payments count twice where their lines or days differ; the form of a table and the README say to give each payment once. To follow: tell at the table what is equal in day and sum, whatever the line. Where the days differ, only one source helps.
- **A payment put by hand on a line of last year's budget**, of a fund that runs on: the page offers the lines of the shown year alone, and the server refuses a payment that the year does not have. Without a column for the budget year such a payment counts in the year of its day, unless somebody writes the choice into `payments.tsv`.
- **What a move would leave in a fund that has not begun** is not shown: such a fund takes no move, and `moves/tried` refuses it too.
- **A number in place of a currency's letters** is read by ISO 4217 for the currencies that the bot knows. One that two currencies share, and `36` without its zero, stay unknown, and a column of such numbers is not proposed by itself.

## What is computed

`moved` = in − out. `available` = granted + moved. `left` = available − spent. A line's `requested`, `granted` and `reported` are its own when the workbook gives them, else the sum of those under it; when both are there and differ, a check says so. `spent` and `moved` are always its own rows and those of all lines under it. The year's total is `total` when given, else the sum. Money is a `BigDecimal`, rounded only when shown.

A move is entered on the page between two lines of one fund and year; one that leaves less than nothing is warned of, not refused.

**Checks**, told as the findings of the published report are, with the same explaining: a line against those under it; the total against its lines; the fund's `reported` against the money table of the published report's page, which its form reads from then on; with step 2 `reported` against `spent`, and a line over what is available. A difference below 1 of the currency is rounding, for the reader and for the checks alike. The two currencies are compared only while a workbook is read, since no local sum is kept.

Nothing is added over funds but one line, as affiliates report it: all that was **spent**, in local money, marked as of all funds, and as "at least" where a payment is not counted, a table did not read, months of a fund are missing, or no table tells anything of a fund that has a line in the year (see "Payments without a line").

## The screen

"Budget", after "Results"; without lines it begins with reading a workbook. The year; then a table for each fund, in its own currency.

- **The table is the budget's own tree**, with its headings (a heading is a row of `lines.tsv` too, its `programme` a direction as `direction:{id}`, paired once) and lines, each line once, and `total` at the end. Columns: requested, granted, moved, spent, left for a running year; requested, granted, reported, and spent when known, for one that is over. Only columns that some line has. Over its budget: said in words and by an icon. Always beside spent: the last day it reaches.
- **An open line**: the lines under it, months, moves with reasons, and its programmes or its activity with their results. A line without a `programme` has its parent's. A line of several programmes stands once and names them all.
- **The list of payments** stands in the place of the budget while it is open: how many payments and what sum are on no line, then the payments, the newest first, each with its line, its category and a suggestion. One, or all that are ticked, get a line and a category with one save.
- **In Results**, a programme and an activity link to their lines; no money stands in the table of Results.

## Where it lives in the code

`metrics.budget` in the core, pure: tables, forms, lines, money, sums, checks. Files behind `ProjectFolder`; requests under `api/budget/`. A save on another version of a file than the one that was read is 412, as everywhere on the page; 409 is for a count that runs, a server that ends, a reading beside another and a thing that is gone. Expenses come through a trait that gives rows, so that an API can be a second source.

## Steps

After "Compared with the report", whose workbook reader it uses. 1: funds, lines, requested, granted, reported, checks, the screen. 2: expenses, rates, moves, left. A pull request each.

## Left to the builder

The words by which headings are proposed; the cards at 400 px; the ids of the checks.

## Known limits

`requested` by line exists only where the year's application is there as a workbook, else only `total`. A table is as current as its export. The headings of a workbook are known by English words alone. A timesheet is no budget. A fund cannot be removed on the page. A month without payments is not told, between two tables or within one. The choices that count nowhere are listed for the year shown, and of other years only their number is told.

## Decided while building

Step 1, 2026-12-27:

- **412**, not the plan's 409, for a file changed since it was read: one meaning for one code.
- **One tolerance, below 1 of the currency**, not the plan's 0.5: a workbook that reads without a note must not leave a finding that stays.
- **Reworded lines** are one line by the same year, parent, number and budgeted sum, since reports reword the plan's lines; the preview shows them apart.
- **`granted` is of one source** in a fund and year: a report's budgeted sums never fill single gaps of it, as a column of two sources does not add up. For this `sources.tsv` keeps `fills`.
- **A report without a column of what was spent** (the template's final report) has its one column of sums as `reported`, and fills no `granted`.
- **An equal sum at a public address** takes the address as its source: what is public need not be hidden later.
- **`explained.tsv`** and its request `PUT api/budget/explained`, as for the published report.
- **`currencies-differ` is no check** but a note while reading: `lines.tsv` keeps no local sums.
- **The reader tells sums that do not add up** in the preview already, so that no wrong tree goes in silently.
- **An application and a report in one workbook**: a person picks the sheet. A workbook of hours by person is refused as no budget.

Step 2, the screen, 2026-12-27:

- **What a move would leave** is asked of the bot (`POST api/budget/moves/tried`, which writes nothing), so that no sum is made in the page.
- **"At least" and "at most" stand in the names of the columns**, and the reason once above the table with a link to the payments not counted.
- **The columns of the sum and of money received always show examples**: a code of an account in their place would be counted as money.
- **Any column can be chosen as the fund**, the proposed ones first, so that a table of several grants need not be counted on one.
- **A table never takes another's place by itself**: the page offers it where payments are in both.
- **The table comes first.** Lines over their budget are marked in it, one sentence above it tells how many are not explained and opens it down to them, and each is explained in the line's details. A line that is over only because of the lines under it is marked so and not counted. What else does not add up stands below the table, closed when there are more than three.
- **Ten names of lines** are shown first, with their whole number and a button for all.
- **Examples of a column with an unknown heading** are given only where all its values are plain numbers of at most seven digits before the point: enough to see a code such as 311, too short for a tax number, a phone or an account. None is given under a heading that tells of a person.
- **A table that is added already**, chosen again, opens as the change of its columns, with its settings.
- **A year that is over** shows what was reported; what the payments make is shown by a switch.

Single payments, 2026-12-28:

- **The server refuses what the page does** (422): a move on a day outside the fund's time or after today, so any move of a fund that has not begun; a part with more digits after the point than its payment; a payment that the year does not have. A move that the file already has stays, and can be taken back.
- **A row with a day or a sum is never the headings**, whatever a person says: its cells would be kept as names of columns. A table without headings has `0` there, and its columns are chosen by their letters.
- **A name of a column that the file does not have is refused** (422) and not repeated in the refusal, since it may be anything, also whom somebody paid. A table that is saved so already stays, whatever its file has now.
- **Which payments need a line** (`needsLine`), what counts again when a table is taken away (`countAgain`) and what may stand in two tables (`maybeTwice`, `maybeIn`) are the server's answers, and no rule of the page.
- **The list takes the place of the budget** on the same screen, and is no tab or dialog: 1,500 payments need the room, and *Back to the budget* leads to the same button.
- **In a form for many, what is left empty stays as each has it**, the line as well as the category, so that a category for many takes no line away. A divided payment is left out of it and told.
- **A payee with several lines last time** gets them all told, and none is taken by a button in the list: nobody knows
  which it is. In the form of the payment each of them is a choice.
- **A line typed in full counts**: its number or its name is taken when the field is left. Other text is told at the
  field, and nothing is saved while it stands there. The same holds for the lines of a move and of the names in a table.
- **What a payment already has may stay**: a line or a category that is gone since keeps no other choice for that
  payment, or for many at once, from being saved. An undo gives such a one back too, as long as the bot runs.
- **A refusal names the payments** by their days and sums, five at most and how many more, never by whom they were paid to.
- **What is ticked and hidden by a filter** stays ticked, and how many these are is told beside the number, with a button to untick them. What the ticked make is told
  by currency beside what is left on the line; the bot adds it up (`POST api/budget/payments/sums`).
- **Undo is of the last save alone**, and only while nobody changed these payments since.
- **A payment without a currency, a sum or a day** says what is missing and where to write it, and takes no line until then.
- **A payment on a line without a rate** is told in the list, since what is left on the line does not change by it.
- **Escape** closes a form only while nothing was typed.
- **A line that the next workbook lacks** is kept while payments are on it, and the preview says so.
