# Named Fields Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a template's parameters or a table's row are read into a named tuple or a case class, and every field that cannot be read is told.

**Architecture:** a call and a table's record each give a `FieldSource`: the texts by the wiki's names. The compiler writes only the names of the fields and their readers (`FieldPlan`, from `Mirror` or `NamedTuple`); one ordinary class, `Fields`, does the reading for both.

**Tech Stack:** Scala 3, ScalaTest. No new library, no macro of our own.

**Spec:** [named fields](../specs/2026-12-30-wikitext-named-fields-design.md), approved 2026-12-30.

**When:** after the pull request of the tables (tasks 1–4 of [its plan](2026-12-30-wikitext-tables-lists.md)). One pull request.

## Global Constraints

- All in `mediawiki4s-wikitext`, package `ua.org.wikimedia.mediawiki4s.wikitext`; no dependency.
- A parameter that is absent, empty or only blanks is absent. Never a default in silence: only an `Option`, or the value given to `over`, may stand for it.
- Text is what `TemplateCall.value` gives; in a table's row, `TableCell.words`.
- A number is digits with a sign and a point; `1 200`, `12,5` and `about 5` are errors.
- Names are compared as written, capitals too.
- `inline` code holds only names and readers.
- Test data is made up; monument lists and what is read from them stay in the cache.
- CONTRIBUTING.md's code style, warnings fatal; decisions and gaps in `wikitext/core/DECISIONS.md`.

## The public face

```scala
trait FieldReader[A]:
  def read(field: Option[FieldValue]): Either[String, A]       // Left: the reason
  def map[B](change: A => B): FieldReader[B]
  def emap[B](change: A => Either[String, B]): FieldReader[B]
object FieldReader:
  val text: FieldReader[String]
  given FieldReader[String]; given FieldReader[Int]; given FieldReader[Long]; given FieldReader[BigDecimal]
  given FieldReader[TableCell]
  given [A](using FieldReader[A]): FieldReader[Option[A]]

final class FieldValue:   def text: String; def cell: Option[TableCell]

final class FieldNames    // field -> the wiki's name; a field that is not in it has its own name
object FieldNames:
  val Same: FieldNames
  def apply(names: (String, String)*): FieldNames
  def of(names: Map[String, String]): FieldNames

final case class FieldError(name: String, text: Option[String], reason: String)
final case class FieldErrors(errors: Vector[FieldError])       // never empty; `message` has one line for each

// on TemplateCall, and as extensions on Map[String, TableCell], a record of a table
inline def as[A <: NamedTuple.AnyNamedTuple]: Either[FieldErrors, A]
inline def as[A <: NamedTuple.AnyNamedTuple](names: FieldNames): Either[FieldErrors, A]
inline def to[A <: Product]: Either[FieldErrors, A]
inline def to[A <: Product](names: FieldNames): Either[FieldErrors, A]
inline def over[A <: Product](value: A, names: FieldNames): Either[FieldErrors, A]
def others(names: FieldNames): Map[String, String]
```

`FieldNames` keeps its pairs as given, so that a name given twice can still be seen: it is refused when first used, not when made, since the settings of one wiki must not stop a program that reads another. Two fields with one name of the wiki are not refused: both read it.

## Decided here, for the owner to look at

1. **`over` reads the fields that `FieldNames` names, and no others.** The design says that a field without a reader keeps its value. A field *with* a reader that nobody named would be read by its own name, and a list's `page` parameter would then overwrite `Monument.page`. So with `over`, what is not named keeps its value. `as` and `to` read every field.
2. **An empty parameter with `over` keeps the value that was there**, also where that is not empty, as the design says; the errors are only of values that are there and cannot be read.
3. **`others` leaves out empty parameters**, as they are absent everywhere else here.

## Review Focus

- A parameter written twice: the last one counts, as for `value`; and `{{t|x|1=y}}`.
- A class with 24 fields or more, with default values, with a type parameter, nested in an object or a method; a field whose name is a keyword or has blanks.
- A name in `FieldNames` that is no field of the class, for `as`, `to` and `over`; a field named to a parameter that the page lacks.
- `Int` beyond its bounds, `+5`, `-0`, `٣` (digits of other scripts), `1e9` for `BigDecimal`, an exponent of a billion: an error in time, no huge number.
- A record of a table whose row ends early; a cell that holds only a comment; `TableCell` asked of a template's parameter.

---

### Task 1: Values and their readers

**Files:**
- Create: `wikitext/core/src/main/scala/…/wikitext/{FieldReader,FieldNames,FieldErrors}.scala`
- Test: `FieldReaderSpec`

**Interfaces:**
- Produces: `FieldReader`, `FieldValue`, `FieldNames`, `FieldError`, `FieldErrors` as above; `private[wikitext] FieldNames.checked(fields: Vector[String]): Map[String, String]`, which throws `IllegalArgumentException` for a name given twice or for a field that is not there, with the name in its message

- [ ] Cases first, and see them fail: `"5"`, `"+5"`, `"-5"` give numbers; `"1 200"`, `"12,5"`, `"about 5"`, `"٣"`, `"1e9"`, `"99999999999"` for `Int` give `Left`; `"12.50"` as `BigDecimal` keeps its scale; absent gives `Left("no value")` for `String` and `Right(None)` for `Option[String]`; a wrong number in an `Option[Int]` is `Left`, not `None`
- [ ] `FieldReader.text.emap(…)` for a type of the test's own; `TableCell` of a template's parameter is `Left("not a cell of a table")`
- [ ] Implement; commit

### Task 2: Templates

**Files:**
- Create: `wikitext/core/src/main/scala/…/wikitext/Fields.scala`
- Modify: `TemplateCall.scala`
- Test: `caller/ReadFieldsSpec` (package `ua.org.wikimedia.caller`), `FieldsSpec`

**Interfaces:**
- Consumes: task 1; `TemplateCall.value`, `positions`
- Produces: `private[wikitext] trait FieldSource { def field(name: String): Option[FieldValue]; def names: Vector[String] }`; `FieldPlan(fields: Vector[String], readers: Vector[Option[FieldReader[?]]])`, public only as far as inlined code in a caller's package needs it, and said to be so in its scaladoc; `Fields.read`, `Fields.over`, `Fields.others` as ordinary methods

- [ ] The three examples of the design as cases, with a class `Site` and a made-up template; all faults of a call are told at once, in the order of the fields, by the wiki's name with its text
- [ ] `over`: a field without a reader keeps its value; named, it throws; an unnamed field with a reader keeps its value although the page has a parameter of that name; an empty parameter keeps the value
- [ ] `others`: what no field is named for, without the empty ones, numbered parameters by their number
- [ ] `assertDoesNotCompile` for a mistyped field of the result and for `to` with a type that has no reader; `compiletime.testing.typeCheckErrors`: the message of the second names the type of the field
- [ ] The first two points of the review focus; a class of 40 fields compiles and reads
- [ ] Implement; `compatCheck`; commit

### Task 3: Rows of tables

**Files:**
- Modify: `Table.scala` or a file `RecordFields.scala` beside it
- Test: `caller/ReadFieldsSpec`

**Interfaces:**
- Consumes: `Table.records: Option[Vector[Map[String, TableCell]]]`, `TableCell.words`, tasks 1 and 2
- Produces: the same methods as extensions on `Map[String, TableCell]`, found without an import (given in the companion that the compiler looks in; if that cannot be, the import is told in the README and the scaladoc)

- [ ] One class read from a template and from a table's row gives the same value
- [ ] A link in a cell: `String` has its label, `TableCell` the cell; a row that ends early: the missing field is absent; a merged cell gives its value to each row
- [ ] Implement; commit

### Task 4: scalawiki's case and real lists

**Files:**
- Create: `wikitext/core/src/test/scala/…/caller/MonumentFieldsSpec.scala`
- Create, in the cache: a script and its README under `perf/{date}-named-fields/`

- [ ] A class like scalawiki's `Monument`, 24 fields, of which `page`, `listConfig` and `otherParams` are no parameters and `id` is `"1"` when the page has none; the cases of its two parsers' specs, with made-up data
- [ ] The monument lists in the cache: for every row and every named field, `over` gives what `value` gives, or the value from before where that is blank; differences 0. How many rows have errors when the numbers are read as `BigDecimal`, with the commonest reasons, goes into the pull request as shares
- [ ] Time: `to` with ten fields beside ten calls of `value`, on those lists, a warm JVM, five runs. Over 1.5 times as long is looked into before going on
- [ ] Commit

### Task 5: Documents and the pull request

- [ ] `wikitext/core/README.md`: a named tuple, a class with names, `over` with a settings file's map, a table's row, a reader of one's own; each compiled in `examples`
- [ ] `DECISIONS.md`: the three points above, numbers, empty parameters, what is left (writing back, nested classes); a sentence in the Java module's design about `call.to(Site.class)` if its plan lacks it
- [ ] A smoke call of `to` in `smoke/`, since inlined code is compiled by the consumer's compiler: it runs on the build's Scala and on the newest 3.x
- [ ] All tests of `wikitext/` and `examples`, scalafmt, scalafix, `compatCheck`, private strings; independent review; pull request
