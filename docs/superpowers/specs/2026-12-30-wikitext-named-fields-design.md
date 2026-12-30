# Named fields: a template's parameters or a table's row as a value

Status: proposed 2026-12-30, awaits the owner. The plan is written once this is approved.

## Why

`call.value("назва")` gives a text or nothing. A program that needs ten parameters writes ten such lines, turns some into numbers, decides ten times what an empty one means, and mistypes a name without anybody noticing. scalawiki's `WlxTemplateParser` is such a class: about 50 lines that take 18 parameters of a monument list's row to the fields of `Monument`, and `WlxTableParser` does it once more for lists that are tables.

**Goals:** the fields are named once, with their types; a mistyped field is an error of the compiler; one way for templates and tables; the wiki's names may come from a settings file, as scalawiki has them; every fault of a row is told, not only the first.

**Not goals:** nested classes, values that a template computes, a schema of a template (TemplateData), writing pages.

**What would make it a failure:** a monument with an empty field where the page has a value, and nobody told.

## Approaches

| | For | Against |
| --- | --- | --- |
| **1. The type tells the fields: a named tuple or a case class (recommended)** | shortest; checked by the compiler; no macro library, Scala's own `Mirror` and named tuples do it | needs a reader for each type of a field; the compiler's message for a missing one is long |
| 2. A list of fields as values, as `Field` and `Record` of the `tables` module | plain, exists there | each field is written twice, in the list and in the class; `wikitext-core` would depend on `tables` |
| 3. `row.name` found while the program runs (`Selectable`) | nothing to declare | all are texts, and a mistyped name is found at run time or never |

Way 1 was tried with Scala 3.9.0: named tuples and case classes, Ukrainian names and names with blanks (`` `Took office` ``), names from a map given at run time. `.nmae` does not compile: "value nmae is not a member of (name : String)".

## What it looks like

```scala
// where they are needed
for row <- call.as[(назва: String, площа: Option[BigDecimal], фото: Option[String])]
yield row.назва

// a class of one's own, by the wiki's names
val names = FieldNames("id" -> "ID", "name" -> "назва", "photo" -> "фото")
call.to[Site](names)

// a row of a table, the same
table.records.map(_.map(_.to[Site](names)))
```

Both give `Either[FieldErrors, A]`: `FieldErrors` has every field that could not be read, by the wiki's name, with its text and the reason.

**scalawiki's `Monument`** has fields that are no parameters (`page`, `listConfig`, `otherParams`) and others with a value of their own when the page has none (`id` is `1`). So a third form begins with a value that has these, and puts in what the page tells:

```scala
val names = FieldNames.of(config.namesMap)
val empty = Monument(id = "1", name = "", page = page, listConfig = Some(config))

for monument <- call.over(empty, names)
yield monument.copy(otherParams = call.others(names))
```

`others` has the parameters that no field is named for. This replaces both parsers of scalawiki; its settings files stay as they are, but for a name there that is no field of the class (`ID`, `type`), which the caller turns into the field's (`id`, `typ`).

## What it means exactly

| | |
| --- | --- |
| A parameter that is absent, empty or only blanks | absent: `None` for an `Option`; for `over` the value that was there; else an error, "no …" |
| Text | as `value` gives it: the source without comments and outer blanks, links and calls as written. In a table's row the cell's `words` |
| `String`, `Int`, `Long`, `BigDecimal`, `Option` of these | have readers. A number is digits with a sign and a point; `1 200`, `12,5` and `about 5` are errors, since only the caller knows what they mean there |
| `TableCell` | as a field of a table's row, for whoever needs its links or its source |
| Any other type | a reader of one's own: `given FieldReader[Year] = FieldReader.text.emap(…)` |
| A name twice in `FieldNames`, or a name for a field that the type does not have | refused with an `IllegalArgumentException` when the names are first used |
| `over` and a field without a reader | keeps its value; if `FieldNames` names it, it does not compile where the names are known, and is refused otherwise |
| A parameter by its number | `` `1` `` as the field's name, or in `FieldNames` |

Names are compared as they are written, capitals too, since a template does so.

## Parts

| Part | What it does |
| --- | --- |
| `FieldReader[A]` | a text, or its absence, to a value or a reason |
| `FieldNames` | field to the wiki's name; what is not in it has its own name |
| `Fields` | the texts by their names: a call or a row gives one; `as`, `to`, `over`, `others` |
| `TemplateCall`, a record of a table | have the four as methods |

All in `mediawiki4s-wikitext`, in Scala 3's own means, no dependency. The part that the compiler writes at each call is kept small: the names and the readers; the reading itself is an ordinary method.

**Java** has neither: there a record class is read by its components (`call.to(Site.class)`), which is a task of the Java module, by the same `FieldReader`s.

## How we know it is right

- Cases for each line of the table above, in the package of a caller; what must not compile is tested too (`assertDoesNotCompile`), and the message for a mistyped field.
- scalawiki's own cases for templates and tables, written again with made-up data, through a class like `Monument` with 24 fields.
- The monument lists that are in the cache, 40 of them: `over` gives for every row what `value` gives, field by field; the count of rows with errors is looked at.
- Time beside `value`: ten fields should cost about what ten calls of `value` do.

## In what order

One pull request after that of the tables, since a table's `records` is one of its two sources. The templates' half needs nothing of it, so it could go first if the tables take long. scalawiki takes it after a release.

Later, if someone asks: the way back, `call.changes(before, after, names)`, which makes an edit for each field that differs and leaves the rest of the page alone, for bots that fill lists.
