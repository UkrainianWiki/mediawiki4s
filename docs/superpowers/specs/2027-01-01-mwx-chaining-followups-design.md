# mwx chaining: the follow-ups

Approved by the owner on 2027-01-01. [Chaining in `mwx`](2027-01-01-mwx-chaining-design.md) landed with its final review's minor findings and one known gap deferred. This design fixes them. It is a small change, so the design is short.

## Intent

A chain should say what it did. It should not claim that it was cut when it wasn't, lose rows without counting them, or drop values over a parameter's limit while counting them as sent. A first Ctrl-C or SIGTERM should end it even while it waits on stdin.

## What changes

1. **A stop while stdin waits.**
   - A daemon thread reads stdin and hands the chain one line at a time, so the chain reads at most one line ahead, never the whole input first.
   - The chain waits for the next line in short polls of the stop signal. A first Ctrl-C or SIGTERM then ends the chain while an open pipe sends nothing. It ends with 130 or 143, and the rows a format holds are still written.
   - The known gap in `api/cli/DECISIONS.md` is removed.
2. **Cut only when there is more.**
   - When the last step's bound is reached while stdin still feeds the first step, the chain looks one line ahead before it says it was cut. So 50 lines without `--all` end as complete.
   - The look ahead waits for the next line, the end of stdin or a stop. With a file or a finished pipe that is at once.
   - In a chain of several steps, a bound reached while a step above is still reading still says cut: how many rows that step has left is not known (my call).
3. **What is left out, counted.**
   - A row whose field is an empty array now counts as left out.
   - So does each value that a condition drops inside an array while the row still sends others.
   - The step's "left out" count is then of rows and values that sent nothing, and the README says so (my call).
4. **Stdin lines.**
   - A line is trimmed of the spaces around it. `BufferedReader` already takes a CRLF file's `\r` with the line end, so that part of the finding was not a fault.
   - A line that is JSON but not an object (a number, a string) gets the message for a line that is not a JSON object. Today it gets "no field".
5. **`--cache-age`:** a number too big for a duration is a usage error with the same message as any other bad age, not an exception.
6. **Completion and `--then`:** completion follows the parser.
   - A `--then` after `--` still starts a step, as `CommandLine` splits there.
   - After the first `--then`, no option is offered but `--then`.
   - `--then=x` is refused by the parser: "--then takes no value". Completion takes it as an option word.
7. **A parameter's own limit on values.**
   - A step's capacity takes the lower of the session's limit and the parameter's own, from paraminfo: `lowlimit`, or `highlimit` when the session has the high limit.
   - Today only `block`'s `pagerestrictions` (10) has a lower one in the recorded sets, and a chain refuses writes, so no read is affected yet. The fix keeps a future one from dropping values.
8. **Long values:** `Template.parse` builds its literals in a `StringBuilder`, not by joining strings, which is quadratic.
9. **`list=querypage` gets an answer key,** `query+querypage results[].title PageTitle`, so a later step can take its titles. Its line in `IdKeyCheck`'s `ReadOutside` reads "no binding yet: apidocs' link graph (mwx's chains)".

## Approaches (for item 1)

- **A thread that reads stdin, a wait that polls the stop signal (chosen):** the chain keeps its rows and its counts, and the look ahead of item 2 comes with it.
- **Quit at once on a first Ctrl-C while stdin waits:** simpler, but a table or JSON holds its rows until the end, and they would be lost.

## Pull requests

- **First:** item 9, which changes a generator input (`codegen/src/main/resources/id-keys.tsv`) and so goes with the regenerated files in a pull request of its own. `IdKeyCheckSpec` and a `LinksSpec` case (querypage's titles feed `titles`) are its tests.
- **Second, independent of the first:** items 1 to 8, all in `api/cli`, with the README's count line and `DECISIONS.md`.

## Not done

- **User names to a later step** (`recentchanges` to `ucuser`) need a user-name kind in `id-keys.tsv` and the link graph, which is more than a fix.
- **The terminal check outside Linux** stays a known gap, since it cannot be tested here.
- **The pipeline API** in the library is a design of its own.
