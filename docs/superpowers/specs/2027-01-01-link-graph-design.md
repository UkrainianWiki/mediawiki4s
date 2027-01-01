# The link graph: which answer fields feed which request parameters

The next step of the owner's order of 2026-12-24 after the tagged sums
([the opaque-ids design](2026-12-22-opaque-ids-design.md), "Continuation"; the idea in
[the response-metadata design](2026-12-24-response-metadata-design.md), "Follow-ups: from a response
to the next request").

## Why

The link graph is the ground for two later steps the owner wants: chaining answers in `mwx`, and a
pipeline API in the library. Both need to know which field of one answer can be sent as which
parameter of the next request, on the same wiki. Typed code already has the link, since a field and
a setter of one opaque type join. This step writes the facts down where a tool can read them, and
shows them.

## Goals

- `apidocs` answers two questions: what a module's answer field feeds (`parentid` of
  `query+revisions` feeds `revids`, `compare`'s `fromrev` and `torev`, …), and what feeds a
  module's parameter.
- `mwx help {action} {words}` shows the fields of each module's answer that feed other requests,
  and on each parameter's line the answer fields that feed it.

## Non-goals

- Chaining in `mwx` and the pipeline API: later steps, each with a design of its own, and the
  `OnWiki` tag with them.
- The answer fields of modules without a typed binding, beyond the keys shared by every answer.
  Recording every module's answer keys from the container is a later option.
- Users: an answer's user is read as a `UserTarget.Actor`, which is not a kind of
  `id-keys.tsv`, so no user field links yet. It is a known gap.
- Timestamps, tags and other strings, which have no kind.

## Anti-goals

- A link that would send a value of the wrong kind: a title to a file parameter without saying it
  must be a file, or a log id to `revisiondelete`'s `ids` without its `type`.
- A link that suggests a value holds on another wiki. Local ids name things of one wiki.

## Decided by the owner (2027-01-01)

- **Coverage:** what is typed. The answer side is `id-keys.tsv`, which `IdKeyCheck` holds to the
  selections' fields both ways, for core and for the packs.
- **Approach:** codegen writes the answer keys into the docs resource, and `apidocs` joins them
  with the request side when asked.

## Approaches

1. **Codegen writes the answer keys into `docs.json`; `apidocs` joins (chosen).** It covers the
   packs and needs no reflection, and the join's rules are code of `apidocs`. It adds one section
   to the resource that codegen and `apidocs` share.
2. **`apidocs` reflects over the bindings' selections** (`Fields.Spec.kind`). It leaves the
   resource as it is, but `TypedBindings` has core's bindings only, and it brings reflection into a
   published module.
3. **Codegen writes the joined links.** `apidocs` would only read them, but the resource grows, and
   a change to a rule needs a regeneration.

## Design

### The answer side in the resource

- codegen's `IdKeys` loads `id-keys.tsv`; until now only core's `IdKeyCheck` read it, and the
  generator starts reading it here. Each set's `docs.json` gets, on each module, `answerKeys`: its
  lines as `{path, kind}`, in the table's order, none for a module without lines; and at its
  top `sharedAnswerKeys`, the `*` lines, in every set.
- A line whose module path is in no set fails codegen's tests (`NameFilesSpec`), naming the line, as a
  stale line of `sum-params.tsv` fails `SumParamsSpec`.
- `apidocs`' reader takes an absent section as none, as it does `groups` and `sums`, and an unknown
  kind fails the read.

### The request side

The resource has it already:

- a parameter's `idType`;
- the `namespace` kind;
- a parameter's `titleForm` (`page`, `file-title`, `file-name`, `category-title`,
  `category-name`, `text`);
- a sum case's send with its `kind` (`revisiondelete`'s `ids` as `LogId` in the case `Logging`).

### The join

- **An id** feeds every parameter of its id type, and every sum case's send of that kind. A link to
  a send names the case and the fixed values the case sends with it (`type=logging`).
- **A namespace** feeds every `namespace` parameter.
- **A title**, by its type:
  - A `PageTitle` feeds the `page` form. It feeds a file or category form only under a condition,
    "when its namespace is File (Category)", which the link carries.
  - A `FileTitle` feeds the `page` form and both file forms, the `file-name` form "without its
    namespace's prefix". A `PageTitle` feeds the `file-name` form "when its namespace is File,
    without the prefix".
  - A `FileName` feeds both file forms, the `file-title` form "with its namespace's prefix added".
    It does not feed the `page` form, where it would name a page of the main namespace.
  - A `CategoryTitle` and a `CategoryName` likewise, for categories.
  - The conditions are for a caller that sends raw values (`mwx`): a typed setter takes either form
    and sends the one its parameter needs.
  - A `TitleText` feeds the `text` form under the condition "in the namespace the request names".
  - A `PageTitle` does not feed the `text` form.
- **The shared keys** (`pageid`, `revid`, `parentid`, `lastrevid`, `logid`, `ns`, `userid`) are
  fields of every module's answer. A raw answer of a module without a binding links through them.
- **The wiki:** every link is on the answer's wiki, but one from a `GlobalUserId`, which holds
  across the farm and says so. A field that names a thing of another wiki (`query+globaluserinfo`'s
  `merged[].id`, `query+globalusage`'s and `query+langlinks`' `title`) gives no link: `Links`
  keeps them in a table of its own (`OtherWiki`), which its spec holds to the docs' keys.
- **The sets:** the join runs over every set that the `ApiDocs` value holds. A `pageid` of core's
  answer feeds a pack's page id parameter on the same wiki.

### `apidocs`

A `Links` over an `ApiDocs`:

- `feeds(module, key)`: the links from that answer field, the shared keys included.
- `fedBy(module, parameter)`: the links to that parameter, or to the sum cases that send it.
- A link has the answer field (its module, or shared; its path; its kind), the parameter (its
  module, its wire name, and the case with its fixed values when it is a sum's send), the condition,
  if any, and whether it holds across wikis.

### `mwx`

`help {action} {words}` lists, in each module's section, the module's answer fields that feed other
requests, each with its kind and the parameters it feeds; each parameter's line says which answer
fields feed it, by the condition they need; and the help ends with the fields of every answer.
(`mwx` has no `help {module} {parameter}`: its help is of an action and the words that select
modules.) A sketch:

```
  answer fields that feed other requests
    fromrevid (RevisionId)  fromrev, torev, edit baserevid, edit undo, … and 31 more
  gcmtitle=  string; fed by: query+categories title; fed by, when its namespace is Category:
             compare fromtitle, …
```

### Pull requests

Two, by the rule of generated code in a pull request of its own:

1. The generator writes `answerKeys` and `sharedAnswerKeys`, with the regenerated resources.
   `apidocs` does not read them yet.
2. `apidocs`' reader and `Links`, `mwx`'s help, and their docs.

## Left to the builder

- The names of `Links`' types and methods, and the order of the links: by module, then by
  parameter, is a sensible default.
- How `mwx help` lays the lines out, and when it shortens a long list of parameters.
- Whether `mwx help` shows a shared key once or for each module.
