package ua.org.wikimedia.mediawiki4s.dumps.history

import java.nio.charset.StandardCharsets.UTF_8

/** Makes lines of an edit history file, without the line's end, from the values a spec names. */
object Rows:

  val Wiki = "ukwiki"

  /** Where each named value goes, counted from 0; kept apart from the reader's own table. */
  private val Positions = Map(
    "wiki" -> 0,
    "entity" -> 2,
    "time" -> 4,
    "summary" -> 5,
    "userId" -> 6,
    "userThen" -> 8,
    "user" -> 9,
    "anonymous" -> 19,
    "temporary" -> 20,
    "page" -> 28,
    "titleThen" -> 29,
    "title" -> 30,
    "namespaceThen" -> 31,
    "namespace" -> 33,
    "pageDeleted" -> 36,
    "pageBegun" -> 38,
    "revision" -> 60,
    "parent" -> 61,
    "hidden" -> 63,
    "bytes" -> 65,
    "delta" -> 66,
    "deletedWithPage" -> 70,
    "tags" -> 77
  )

  /** A plain edit; the columns that the reader has no use for hold a text of their own. */
  private val Plain = Map(
    "wiki" -> Wiki,
    "entity" -> "revision",
    "time" -> "2025-03-04 05:06:07.0",
    "summary" -> "an example summary",
    "userId" -> "1001",
    "userThen" -> "ExampleUserBefore",
    "user" -> "ExampleUser",
    "anonymous" -> "false",
    "temporary" -> "false",
    "page" -> "101",
    "titleThen" -> "Example_before",
    "title" -> "Example_page",
    "namespaceThen" -> "2",
    "namespace" -> "0",
    "pageDeleted" -> "false",
    "pageBegun" -> "2024-01-02 03:04:05.0",
    "revision" -> "7002",
    "parent" -> "7001",
    "hidden" -> "",
    "bytes" -> "1500",
    "delta" -> "-20",
    "deletedWithPage" -> "false",
    "tags" -> "visualeditor,mw-reverted"
  )

  /** The values of a plain edit, but for `changes`, in the order of the columns. */
  def values(changes: (String, String)*): Vector[String] =
    val named = (Plain ++ changes).map((name, value) => Positions(name) -> value)
    Vector.tabulate(78)(at => named.getOrElse(at, s"unread$at"))

  def bytes(values: Vector[String]): Array[Byte] = values.mkString("\t").getBytes(UTF_8)

  def line(changes: (String, String)*): Array[Byte] = bytes(values(changes*))
