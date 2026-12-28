package ua.org.wikimedia.mediawiki4s.wikitext.suites

import scala.annotation.tailrec

/** A tree as Sweble's tests print it: `WtTemplate( name = WtName[ [0] = "a" ], … )`. */
enum SwebleTree:

  case Text(value: String)

  /** A number, `true`, `-` for nothing, or what stands between the pieces of a node's `rtd`. */
  case Word(value: String)

  /** A node of a `kind`, such as `WtTemplate`; its children in a list have no name. */
  case Tree(kind: String, children: Vector[SwebleTree.Child])

object SwebleTree:

  final case class Child(name: Option[String], value: SwebleTree)

  extension (tree: Tree)

    def child(name: String): Option[SwebleTree] =
      tree.children.find(_.name.contains(name)).map(_.value)

    /** The nodes and texts in the lists of `tree`, without its named children. */
    def listed: Vector[SwebleTree] = tree.children.filter(_.name.isEmpty).map(_.value)

    /** `tree` and every node in it at any depth, a node before what it holds. */
    def all: Vector[Tree] =
      tree +: tree.children.map(_.value).collect { case it: Tree => it }.flatMap(_.all)

  /** Reads a printed tree, but for its warnings, which are free text, and its `entityMap`, which
    * holds nodes that stand in the tree again.
    */
  def read(printed: String): Tree =
    val lines = withoutLists(printed.linesIterator.toList, Vector.empty).mkString("\n")
    val between = Piece.replaceAllIn(lines, "")
    // The message does not quote the text, which may be that of a real page.
    require(between.isBlank, s"${between.strip.length} characters that are no part of a tree")
    val top = Piece
      .findAllMatchIn(lines)
      .foldLeft(List(Open("", None, Vector.empty, None)))((open, piece) =>
        next(open, piece.matched)
      )
    top match
      case List(Open(_, _, Vector(Child(_, tree: Tree)), _)) => tree
      case _ => throw IllegalArgumentException("not one whole tree")

  /** A node that is still being read. `key` is the name of the child that follows. */
  private final case class Open(
      kind: String,
      name: Option[String],
      children: Vector[Child],
      key: Option[String]
  ):
    def add(value: SwebleTree): Open = copy(children = children :+ Child(key, value), key = None)

  private def next(open: List[Open], piece: String): List[Open] = (open, piece) match
    case (inner :: outer, Key(name))    => inner.copy(key = Some(name)) :: outer
    case (inner :: outer, Quoted(text)) =>
      inner.add(Text(PythonTokens.unescaped(text))) :: outer
    case (inner :: outer, Opening(kind)) =>
      Open(kind, inner.key, Vector.empty, None) :: inner.copy(key = None) :: outer
    case (inner :: next :: outer, ")" | "]") =>
      next.copy(key = inner.name).add(Tree(inner.kind, inner.children)) :: outer
    case (inner :: outer, Other(word)) => inner.add(Word(word)) :: outer
    case _                             => open

  /** The lines without the lists of the two properties that are left out. */
  @tailrec
  private def withoutLists(lines: List[String], done: Vector[String]): Vector[String] =
    lines match
      case Nil                           => done
      case LeftOut(indent, last) :: rest =>
        // A list of several lines ends with a bracket that is indented as its first line is.
        val isOpen = last == "[" || last == "{"
        val ends = Set(s"$indent]", s"$indent}")
        withoutLists(if isOpen then rest.dropWhile(!ends(_)).drop(1) else rest, done)
      case line :: rest => withoutLists(rest, done :+ line)

  private val LeftOut = """(\s*)\{[PA]\} (?:entityMap|warnings) = .*?(.)""".r

  private val Quoted = """"([^"\\]*+(?:\\.[^"\\]*+)*+)"""".r
  private val Key = """(\w+) =""".r
  private val Opening = """(\w+)[(\[]""".r
  private val Other = """([-+<>\w]+)""".r

  /** A comma, the mark of a property and the number of a list's child say nothing. */
  private val Piece =
    s"""$Quoted|,|\\{[PA]\\}|\\[\\d+\\] =|$Key|$Opening|[)\\]]|$Other""".r
