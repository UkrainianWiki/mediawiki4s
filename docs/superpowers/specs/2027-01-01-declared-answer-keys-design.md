# Declared answer keys: the id reads outside selections

Date: 2027-01-01. Status: approved by the owner on 2027-01-01. The second of the four pieces of [the response-metadata design](2026-12-24-response-metadata-design.md)'s known gaps that the owner chose on 2027-01-01; the first is the resume tokens.

## Intent

A wrong key or a wrong id type in a hand-written decoder should fail a test, as it does in a selection.

`IdKeyCheck` compares each selection field that reads an id, a namespace or a title with `id-keys.tsv`. It does not see what decoders read by hand (`PageId(edit("pageid").num.toLong)` in `Edit`) or through an upickle reader (`PageEntry`, `Backlink`). Those are in about 30 files of `core` and the packs, and only a review checks them.

## What changes

1. **`AnswerKey[A]`**, a value that names a key and the type read from it:

   ```scala
   // in object Edit
   private[mediawiki4s] val PageIdKey = AnswerKey[PageId]("pageid")
   private[mediawiki4s] val OldRevId = AnswerKey[RevisionId]("oldrevid")

   // in its decoder
   PageIdKey.required(edit)   // fails naming the key when it is absent
   OldRevId.optionalId(edit)  // None when absent, null or 0
   ```

   It has the reading and the failures of `BindingSupport.requiredKey` and `optionalKey`, and takes another reader where a wiki sends a number as text (`BindingSupport.wholeNumber`). It records the kind by `ValueKind`, as a field does.
2. **Its path** is the key's place in the answer object, as `id-keys.tsv` writes it (`merged[].id`). The read takes the last part from the object that holds it.
3. **Who declares it:** the binding object, also for a model that several bindings could share, since a line of the table belongs to a module. A model read in several bindings (`PageLink`, `ParsedLink`) holds its keys relative to its row, and each binding declares them at their place in its answer (`links[].title`). `IdKeyCheck` finds the declared keys by reflection, as it finds the selections.
4. **The fixed rows** (`PageEntry`, `PageLink`, `ParsedLink`, `CategoryMember`, `EmbeddedInPage`, `Backlink` and its form with `via`) get readers written with the keys in place of `macroR`.
5. **The check, both ways,** as for fields: a declared key needs its line and its kind, and a line needs a field or a key. The entries of `ReadOutside` and `Nested` that name a reader go; those for modules without a binding stay, until the fourth piece.
6. **A scalafix rule** for the main code of `core` and the packs, the generated code left out: an id, namespace or title type made directly from a JSON value is refused, with a message that names `AnswerKey`. Places that rightly do it (`IdCodecs`, a value whose type another key decides) carry a `scalafix:ok` with the reason.
7. **`id-keys.tsv`** gets the lines the declared keys need, such as `edit newrevid RevisionId`.

What a decoder gives for a valid answer does not change. An error's text may, since a declared key that is absent or mistyped now fails naming the list, the module or the field, the key and the row, with the row's index for the rows of a field or a prop. Two kinds of malformed answer that used to be read fail since: `null` for a required `pageid`, `ns` or `title`, and a value of the wrong type for a protection's `source`, a `blockid` or an optional `pageid`, which was read as none.

## Approaches

- **Declared keys (chosen by the owner, 2027-01-01):** the check sees what the decoder reads, also where the keys depend on the outcome.
- **Whole rows through `Fields`:** no new type, but a required field fails when its key is absent, so answers with several outcomes (`Purge`, `Edit`) do not fit.
- **Only a scalafix rule** that compares the code with the table: fewest changes, but it guesses the module from the file and sees no upickle model.

## What stays outside

- **The query engine's own reads** (a page's `pageid`, `ns` and `title`, the title map), and the same page header that `Revisions.history` reads: they belong to no module, and the engine's specs pin them (my call).
- **Values whose type another key decides:** `revisiondelete`'s `ids` by its `type`, and a warning of `upload`, whose name decides what its value is. They are listed with the reason.
- **User names, timestamps and tags:** the third piece.
- **Whether a key may be absent or 0:** no check settles it.

## What it gives `mwx`

The new lines go into `docs.json` as answer keys, so `mwx help` shows more links, such as what `edit`'s `newrevid` feeds. Chains do not gain from a write's answer, since they refuse writes. They gain the rows of reads that have no line yet, such as `prop=links`, `templates` and `images`.

The titles of `parse`'s `langlinks` and `iwlinks` are pages of other wikis: they go into `Links.OtherWiki` in the same pull request as their lines, so they never make a link.

## Tests

- The existing scripted specs of each binding pass as they are, but for an error's text.
- `AnswerKey`: required, optional, 0 as none, a key that is absent or of the wrong type, a nested path.
- `IdKeyCheck`: a declared key of the wrong kind, one without a line, and a line that nothing declares each fail, named.
- The rule: it flags `PageId(x("pageid").num.toLong)`, `.map(RevisionId(_))` after a JSON read and `PageTitle(x("title").str)`, and leaves `PageId(5)` alone.

## Pull requests

Two, by the rule of generated code in a pull request of its own:

1. The new lines of `id-keys.tsv` with the regenerated `docs.json`, the lines held in `ReadOutside` until the second.
2. `AnswerKey`, the decoders, the check, the rule, and `api/core/CLAUDE.md`, which today asks a review for these reads.

## Left to the builder

The names, whether the rule is syntactic or semantic, and the order of the files.
