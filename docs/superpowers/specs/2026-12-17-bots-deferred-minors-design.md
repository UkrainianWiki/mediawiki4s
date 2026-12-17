# Bots: the minors deferred from the direct-style, ox and Ctrl-C changes

A short design: the points the final reviews of the three changes of
[the direct-style and ox design](2026-12-15-bots-direct-style-and-ox-design.md) graded minor and
left for later, in one pull request after them.

## Intent

Each point is small, but four of them change what an operator is told when a run ends badly: a
wiki that reads `not verified` where a rerun is needed, a sensitive name's log entry left visible
with nothing among the leftovers saying so, a fatal error printed unmasked, and SIGTERM reported as
Ctrl-C. The rest make two tests prove what their names say and tidy the code and docs.

Non-goals: grouping the not-sent items of the report (a change of the report's format, not a fix);
a typed scalafix rule for effect types (the regex stays a tripwire, documented as one).

## Approaches

One pull request of small fixes, each with its own test, was the only one considered for the code;
the alternatives were per point:

- An id whose two halves end differently (the other parts failed, the text not sent): keep the
  failure as the id's outcome and carry a separate "something was cut" flag on `SiteOutcome`, or let
  `NotSent` win. The flag keeps the failure's description but adds a field every reader of
  `SiteOutcome` must know; `NotSent` winning is one rule in one place, and the rerun sends the whole
  id again either way. **Chosen: `NotSent` wins** (my call; costs the failure's description of that
  one id in the report).
- A fatal error: catch it in `FanOut` (catching fatal errors in a library helper is wrong: the JVM
  may be unusable) or at `Main`'s edge, the only place a result becomes an exit code. **Chosen: the
  edge.**

## The design

1. **SIGTERM exits 143.** `CtrlC` quits with 128 plus the signal's number: `130` for INT, `143` for
   TERM (`CtrlC.QuitCode` for INT, `CtrlC.TermCode` for TERM). The handler takes the code it quits
   with. README's exit codes name both.
2. **`NotSent` wins over a failure of the other half.** In `Applier.suppressAll` an id's outcome is
   `NotSent` when any of its halves was not sent, else the first refusal or failure, else `Done`. A
   wiki with such an id reads `not applied`. One refusal ranks above `NotSent`: a deleted revision
   refused as sharing its timestamp with one not planned (`WikiSiteWriter.SameTimestamp`) is
   handed off whole, and a rerun would only meet the same refusal, so its hand-off is kept (found
   by the final review).
3. **A failed hide of a stop-first block's log entry is a leftover.** After a stop in the stop-first
   stage, a wiki whose block was done but whose entry was not hidden reads
   `not searched; block log entry not hidden`, not just `not searched`: a rerun finds the account
   blocked, plans no block and so no entry hide, so the operator must hide it by hand.
4. **A fatal error at `Main`'s edge.** Any `Throwable` that leaves the run (a fatal error, or
   anything the run did not turn into a result) is printed as `stopped: {SafeError.describe}` on the
   standard error, and the process exits `1`. Nothing reaches the JVM's default handler, which
   prints the message and the stack trace.
5. **Tests that prove their names.** FanOutSpec's "leave the other jobs running when one fails"
   checks that the other jobs are not interrupted for a while after the failure; RunStopSpec's
   stop-first test runs with `--parallelism 1` so the second wiki's block is exactly `NotSent`.
6. **Tidying.** The blank line inside `Finder`'s scaladoc block goes; `Applier.site`'s `work` helper
   goes on fewer lines if scalafmt allows; CLAUDE.md says "direct style" on `botsCommon` and
   `botsOversight` rather than on the `bots` aggregate; `docs/code-style-tooling.md` says the
   `effectPolymorphism` rule is a regex tripwire (it misses other names for a type constructor and
   the effect libraries' own classes, and matches comments).

## Left to the builder

The wording of the README lines and the scaladoc; the exact test values.
