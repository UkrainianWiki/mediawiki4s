# model

`mediawiki4s-model`: ids, titles, users, records and the port for Wikidata's items, which every group shares. Decisions and gaps are in [DECISIONS.md](DECISIONS.md).

**It depends on no library, JSON included.** `core` depends on it, and has the codecs of its types (`json.IdCodecs`). As a project of its own it cannot import anything of the API or of a JSON library, so a dump reader or a database module can produce its values without `core`.

## The opaque types

An id, a namespace, a title and a user's name are opaque types: `PageId(101)`, `.value`, matched as `PageId(101L)`. Each prints as what it holds and is sent and read as that.

- **Each compares with `==` only with its own kind,** by a `CanEqual` given in its companion, which a new type needs too. The build does not turn on `strictEquality` ([why](../docs/code-style-tooling.md)).
- **Titles and names read every `_` as a space and fold nothing else.** The rest is the wiki's business (`TitleCodec`). A pattern's literal is compared as written: `PageTitle("Example_page")` never matches.
- **What the library answers and takes is one of them,** by the bindings, the generated setters and the dump tables; [docs/compatibility.md](../docs/compatibility.md#ids) names the setters that still take a `String` or a `Long`. Not yet typed are some titles and names in the ports of the metrics and the popular bot.

| Package | What it holds |
|---|---|
| `id` | the ids, each by its own name (`AbuseFilterId` is on the wiki that keeps the filter); `EntityId` of an item or a property, which only `parse` makes |
| `title` | `Namespace`; the titles, below; `TitleCodec`, one wiki's rules, from a `SiteInfo`; what else a wiki decides (`LinkRules`, `FileRules`, `MarkupWords`, `SpecialPages`) |
| `user` | `UserName`, `UserTarget`, `TemporaryNames` |
| `record` | a page, a revision, a file and an account from any source: what a source may not carry is an `Option`; a project's `Rating` of an article, with the wiki's own words for the grades |
| `item` | `EntitySource`, the port for items; `TimeValue`, a date as Wikibase writes it |

- A user's or a global account's id from a wiki is never 0. `UserLookup.MissingId` of `core` echoes the number that the caller asked for.
- `Namespace` has no `IdNumber` (`core`'s, for ids that are never 0), since 0 is the main namespace.
- A selection's id and title keys get their types from codegen's `id-keys.tsv`, which `IdKeyCheck` checks.

## Titles

| Type | What it is |
|---|---|
| `PageTitle` | a page's title with its prefix, as the API writes it |
| `FileTitle`, `CategoryTitle` | its subtypes, always with the canonical prefix; made by `File(name)` and `Category(name)` |
| `FileName`, `CategoryName` | the name without the prefix; `.title` gives the title |
| `TitleText` | a title's text without its namespace; `.inMain` its title in the main one |

- An entry point that takes a file or a category in either form takes an `A` with a `FileForm[A]` or `CategoryForm[A]`, and `PageForm` for any page.
- `TitleCodec.title` is `None` for a namespace that the codec does not list. `asFile` and `asCategory` of the codec apply the wiki's case rule and leave out a fragment; those of `PageTitle` keep the text.
- The first letter is `FirstLetter`'s, MediaWiki's rule by the wiki's language. A codec made of parts knows the language only by `forLanguage`.

## Users

- `UserTarget` is what a `user` parameter names; `UserTarget.Actor` are the four that act. The constructors check nothing: the wiki refuses.
- `UserTarget.parse` reads a form by the text alone, so a temporary account's name is a `Name`; only the wiki's `TemporaryNames` tell.
- `UserName.typed` is for a name that a person typed, `TitleCodec.userName` the same without that wiki's own prefixes. The constructor is for a name that a wiki gave.

## Records

- `Revisions`, `ImageInfo` and `Users` of `core` offer `recordFields` and a pure `toRecord`; `Info.toRecord` converts its `default` row. `Users.toRecord` leaves `globalId` as `None`.
- A name may equal a binding's (`title.SiteInfo` and `modules.SiteInfo`, `session.UserInfo` and `modules.UserInfo`): a binding is named after its module, and a caller who needs both imports one under an alias.
