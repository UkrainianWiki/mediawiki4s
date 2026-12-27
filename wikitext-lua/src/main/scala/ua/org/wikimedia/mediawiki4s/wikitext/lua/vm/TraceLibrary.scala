package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import Machine.Level

/** `debug`, of which LuaSandbox leaves `traceback` alone. */
private[vm] object TraceLibrary:

  def open(machine: Machine): Unit =
    Libraries.table(machine, "debug")("traceback" -> traceback): Unit

  /** So many levels are told before `...`, and after. */
  private val First = 12
  private val Last = 10

  private def traceback(arguments: Arguments): Array[Value] =
    val asked =
      Option.when(arguments.length > 1)(arguments(1 + 1)).flatMap(arguments.machine.number)
    val shown = if asked.isDefined then arguments.values.init else arguments.values
    // As in C, all texts that were given are joined, and what is no text comes back
    if shown.nonEmpty && Arithmetic.text(shown(0)).isEmpty then Array(shown.last)
    else
      val machine = arguments.machine
      val levels = lines(machine, asked.fold(1)(Arithmetic.toInt))
      val trace = s"${if shown.isEmpty then "" else "\n"}stack traceback:$levels"
      Array(machine.joined(shown.flatMap(machine.text) :+ LuaString.ofRaw(trace)))

  private def lines(machine: Machine, from: Int): String =
    val levels = if from < 0 then 0 until 0 else from until machine.levels
    val before = (First - from).max(0)
    def told(some: Range) = some.map(level => line(machine.frame(level)))
    val lines =
      if levels.length <= before + Last then told(levels)
      else told(levels.take(before)) ++ ("..." +: told(levels.takeRight(Last)))
    lines.map(line => s"\n\t$line").mkString

  private def line(level: Level): String = level match
    case Level.Running(frame, called) =>
      val place = if frame.isHost then "[C]:" else frame.place.stripSuffix(" ")
      val what = called match
        case Some(name)           => s"in function '${name.text}'"
        case None if frame.isHost => "?"
        case None                 =>
          val code = frame.running.code
          if code.line == 0 then "in main chunk"
          else s"in function <${code.chunk.inErrors}:${code.line}>"
      s"$place $what"
    case _ => "(tail call): ?"
