# The popular bot's second count of a day: where its time went

Measured on 2026-12-26 on `uk.wikipedia`, reading anonymously (50 titles a request), with every
month's page views already on disk, one run each.

A count that found a redirect list of the same day in the store took over 15 minutes, for two
reasons:

- **The targets were asked of the wiki.** The store kept the redirects, but where they lead only for
  the titles a count had asked about. A later count of another period no longer had the dump's tables,
  so it asked the wiki about every other target, 50 at a time: about 13 minutes, by the times of the
  store's files.
- **The kept and the fresh answers were joined again for each title**, two maps of up to 141,524
  entries: still running after more than 5 minutes, by the thread's stack.

Now the targets that the dump's tables settle are resolved and saved with the list, and the two maps
are joined once:

| Count | Time |
| --- | --- |
| The first of the day, November 2026 | 116 s |
| Then another period, all of 2025 | 62 s |

Of the first, reading the dump's `redirect` and `page` tables (1,159,138 and 5,417,426 rows) took
54 s, the changes since the dump 30 s, resolving all 589,628 targets offline 9 s (585,542 settled),
and the rest, 82 targets asked and the final look-ups, 18 s. The second asked about 169 targets. The dump's files are
not kept, so the first count of another day downloads them again.
