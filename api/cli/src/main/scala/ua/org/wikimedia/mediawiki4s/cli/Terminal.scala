package ua.org.wikimedia.mediawiki4s.cli

import java.io.Console
import java.util.Arrays

/** Where the operator talks to the bot. A prompt and a printed line are the bot's own text: what
  * they show is masked by the caller.
  */
trait Terminal:

  /** An answer typed with the echo off, as a password is; `""` at the end of the input. */
  def readHidden(prompt: String): String

  /** An answer typed with the echo on; `""` at the end of the input. */
  def readLine(prompt: String): String

  def println(line: String): Unit // scalafix:ok DisableSyntax.println

object Terminal:

  /** The process's console ([[of]] `System.console`). */
  def system: Terminal = of(System.console())

  /** A terminal on `console`; a [[UsageError]] when there is none (the input or the output is not a
    * terminal), since the hidden input and the confirmations need one.
    */
  def of(console: Console | Null): Terminal =
    val c = Option(console).getOrElse(throw UsageError("no console: run the bot in a terminal"))
    new Terminal:
      // Console answers null at the end of the input: read as an empty answer.
      def readHidden(prompt: String): String =
        Option(c.readPassword("%s", prompt)).fold("") { typed =>
          val answer = String(typed)
          Arrays.fill(typed, ' ')
          answer
        }
      def readLine(prompt: String): String =
        Option(c.readLine("%s", prompt)).getOrElse("")
      def println(line: String): Unit = // scalafix:ok DisableSyntax.println
        c.writer().println(line) // scalafix:ok DisableSyntax.println
        c.writer().flush()
