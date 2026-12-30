# Decisions and known gaps of `mediawiki4s-cache`

A new decision or gap goes here.

## Known gaps

- `mediawiki4s-cache` is for the blocking backend only (`Backend[Identity]`), its files are removed by nobody, and a listing whose answers have expired in part is put together of two times. Nothing keeps a page until it changes: a caller caches so, keyed by `wiki.pages.revisionIds`.
