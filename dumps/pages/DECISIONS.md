# Decisions and known gaps of `mediawiki4s-dumps-pages`

A new decision or gap goes here.

## Known gaps

- `mediawiki4s-dumps-pages` reads the newest revision of each page only. `PageFile` compares no checksum. Kept files are removed by nobody but for those the site has made again (`run.files` tells the sizes before a download), and `head` of a run that is kept downloads its first file whole. Without a kept folder each read asks the site again, and a slow caller holds the connection open. A function of a streamed read that starts a thread of its own, which asks the same `PageDumps`, and waits for it waits for ever. An older file can lie under a newer list of the same folder when a process is killed between placing it and looking at the list. A temporary account reads as `Contributor.Named`, since the XML does not tell it from another. The pages that end in the last block of a packed file cut short (about 900 kB of text, more when it repeats itself) are lost with it, and the error names the page before them.
