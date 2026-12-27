package ua.org.wikimedia.mediawiki4s.wikitext.expand

import Result.Text

/** The functions of ParserFunctions that take a title apart at its `/`. */
private[expand] object Paths:

  val ById: Map[String, FunctionCall => Result] =
    Map("titleparts" -> titleParts, "rel2abs" -> absolute)

  /** Which argument of `#titleparts` tells how many parts it gives, and which where they begin. */
  private val CountAt = 1
  private val StartAt = 2

  /** Into how many parts `#titleparts` cuts a title at most. */
  private val MostParts = 25

  private def titleParts(call: FunctionCall): Result =
    val titles = call.run.titles
    Text(
      titles
        .read(call.first)
        .fold(call.first): title =>
          val parts = titles.format(title).split("/", MostParts).toVector
          val length = PhpNumber.whole(call(CountAt))
          val offset = PhpNumber.whole(call(StartAt))
          slice(parts, if offset > 0 then offset - 1 else offset, length).mkString("/")
    )

  /** `array_slice`: a negative offset counts from the end, and so does a negative length; 0 stands
    * for all that is left.
    */
  private def slice(parts: Vector[String], offset: Long, length: Long): Vector[String] =
    val from = if offset < 0 then math.max(0, parts.size + offset) else math.min(offset, parts.size)
    val rest = parts.drop(from.toInt)
    if length == 0 then rest
    else if length < 0 then rest.dropRight(math.min(-length, rest.size).toInt)
    else rest.take(math.min(length, rest.size).toInt)

  /** The path that `first` is when it is read from the page of the second argument. */
  private def absolute(call: FunctionCall): Result =
    val from =
      if call(1).nonEmpty then call(1) else call.run.titles.format(call.run.page)
    val to =
      call.first.substring(0, call.first.lastIndexWhere(char => char != ' ' && char != '/') + 1)
    Text:
      if to.isEmpty || to == "." then from
      else
        val isRelative = Vector("/", "./", "../").exists(to.startsWith) || to == ".."
        val path = if isRelative then s"$from/$to" else to
        val parts = path.split('/').toVector.filterNot(part => part.isEmpty || part == ".")
        climbed(parts)
          .map(_.mkString("/"))
          .getOrElse:
            val notice = call.run.notice("pfunc_rel2abs_invalid_depth", parts.mkString("/"))
            Marks.errorStrong(Escaping.htmlOnce(notice))

  /** `parts` without each `..` and the part before it; `None` when there is none before. */
  private def climbed(parts: Vector[String]): Option[Vector[String]] =
    parts.foldLeft(Option(Vector.empty[String])): (reached, part) =>
      reached.flatMap: above =>
        if part != ".." then Some(above :+ part)
        else Option.when(above.nonEmpty)(above.init)
