# api/ext-wikimedia

The bindings of the extensions on Wikimedia's wikis, package `wikimedia`. What holds for every pack is in [api/CLAUDE.md](../CLAUDE.md#the-extension-packs), and how a binding is made in [core/CLAUDE.md](../core/CLAUDE.md#adding-a-new-api-action). A new decision or gap goes in [DECISIONS.md](DECISIONS.md). The scaladoc of each binding says what its fields are and when the server leaves one out.

| Binding | Module | What it is |
|---|---|---|
| `GlobalUserInfo` | CentralAuth, `meta=globaluserinfo` | a call of a selection, `None` for no such account; `byName`; `toRecord` |
| `SetGlobalAccountStatus` | CentralAuth's global lock and hide | a typed write |
| `GlobalUsage` | `prop=globalusage` | a prop module of a selection |
| `PageImages` | `prop=pageimages` | a prop module of a selection, read from the page object |
| `Extracts` | TextExtracts, `prop=extracts` | a prop module of a fixed row |
| `AbuseLog` | AbuseFilter, `list=abuselog` | a list module of a selection, not a generator; `byUser` |
| `SiteMatrix` | `action=sitematrix` | a paged call of a selection |
| `ProjectPages` | PageAssessments, `list=projectpages` | a list module of a fixed row and a generator; as a generator without the ratings, which the server cannot give there |

PageAssessments' three modules are a set of their own, `assessments`, recorded from the English Wikipedia, since Commons does not have the extension; their bindings are in the package `wikimedia.assessments`, and `AssessmentsBindingsSpec` makes for it the checks that `WikimediaBindingsSpec` makes for `wikimedia`.

On a wiki without the extension each fails with `ModuleUnavailable`, but `SetGlobalAccountStatus`, whose token cannot be fetched there ([DECISIONS.md](DECISIONS.md)). A decoder of a `meta` or a `list` module calls `ModuleUnavailable.check` first.

## Traps

- **What a reader may not see:** a hidden account reads as missing (`None`) without `centralauth-suppress`. The server leaves out the abuse log's entries that the reader may not see, and sends others without their filter's id and details.
- **A refused lock or hide may have been applied in part.** The refusal of `adminLockHide` comes as an HTTP 200 answer with `error`, which the decoder reads first; it carries the state as `stateAfter`. REL1_43 does not roll back, and master does not check its rollback, so the caller reads the account again with `GlobalUserInfo`.
- **`reason` must be set** on every call, an unlock too: without it master fails before anything changes. A state after the call may differ from what was asked, since `""` for `locked` or `hidden` is read as not set.
- **A filter's id is a `FilterRef`**, `Local` or `Global`: the numbers of the two belong to different wikis.
- **REL1_43** sends `""` for the `revid` of an abuse log entry to a reader who may not see the filter's details; it is read as `None`.
- **`SiteMatrix` sends its own `smlangprop=site`** whatever the params set, and is continued by the older `query-continue`, which the pager follows for it.
