# api/ext-wikibase

The bindings of Wikibase's modules, package `wikibase`. What holds for every pack is in [api/CLAUDE.md](../CLAUDE.md#the-extension-packs), and how a binding is made in [core/CLAUDE.md](../core/CLAUDE.md#adding-a-new-api-action). The scaladoc of each binding says what its fields are and when one is `None`.

| Binding | Module | What it is |
|---|---|---|
| `WbGetEntities` | `action=wbgetentities` | a call of a selection: an `EntityLookup` for each entity (`Found`, `MissingId`, `MissingTitle`), in the wiki's order |
| `WbSearchEntities` | `action=wbsearchentities` | a call of a fixed row: one page of hits, `WbSearchPage` |
| `WbEntityUsage` | `prop=wbentityusage` | a prop module of a fixed row, on the wikis that show Wikibase's items |

On a wiki without the module each fails with `ModuleUnavailable`.

- Terms, statements and sitelinks are JSON as Wikibase sends them, and the pack has no datamodel of them: `model.Statements.read` alone types the statements of `claims` (values, ranks and qualifiers, not references); a date is `model`'s `item.TimeValue`.
- `byIds` refuses no id and more than 500 inside `F`. It does not split: the caller splits a longer list by its session's `multiValueLimit`, 50 or 500.
- `WbSearchEntities` is no `PagedCall`, since Wikibase continues it by a key of its own (`search-continue`): `next` is the value for the next page's `continue`.
- A caller's `props` is never sent: `WbGetEntities` takes it from the selection, and `WbSearchEntities` leaves the server's default.
- The wiki may leave out the last rows of `WbEntityUsage` in a nearly full answer, and does not tell it.
