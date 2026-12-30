# Decisions and known gaps of `mediawiki4s-ext-wikimedia`

A new decision or gap goes here.

## Known gaps

- `SetGlobalAccountStatus` on a wiki without CentralAuth fails with the session's `DecodeError` for the missing `setglobalaccountstatus` token (`meta=tokens` does not know the type) before the write is sent, so the outcome is known (nothing sent), not with `ModuleUnavailable`, which only a request carrying the caller's own token reaches. Its CentralAuth behaviour is scripted from the PHP source, never run against a server.
- `GlobalUserInfo` does not read the local accounts the server lists under `missing` for a name without a global account (with `guiprop=unattached`): the raw tier has them. An account or a local account without a recorded registration or attachment time reads as the time of the request, which is what CentralAuth sends (`wfTimestamp` of null).
