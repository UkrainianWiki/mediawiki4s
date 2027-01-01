package ua.org.wikimedia.mediawiki4s.bots.popular.cli

import java.io.{BufferedReader, IOException, InputStream, InputStreamReader}
import java.nio.charset.StandardCharsets.UTF_8

import ua.org.wikimedia.mediawiki4s.bots.ui.{Keeper, SignIn}

/** What the UI and the program that keeps its sign-in (`--sign-in-from-input`) say to each other, a
  * line each.
  *
  * To the bot: at its start `sign-in {token}`, the one kept from an earlier run, or `nothing-kept`;
  * then `kept` or `not-kept`, the answers to a `keep`. From the bot, after its address:
  * `keep {token}`, to be kept in place of the one before, and `forget`. Any other line is ignored,
  * so either side may be the newer one.
  */
private[popular] object Pipes:

  /** A line to the bot. */
  enum Told:
    case Resume(refreshToken: String)
    case NothingKept
    case Kept(yes: Boolean)

    override def toString: String = this match
      case Resume(_)   => "Resume(***)"
      case NothingKept => "NothingKept"
      case Kept(yes)   => s"Kept($yes)"

  private val ResumeWord = "sign-in "
  private val KeepWord = "keep "

  def read(line: String): Option[Told] = line match
    case "nothing-kept"                   => Some(Told.NothingKept)
    case "kept"                           => Some(Told.Kept(true))
    case "not-kept"                       => Some(Told.Kept(false))
    case _ if line.startsWith(ResumeWord) =>
      Some(line.stripPrefix(ResumeWord)).filter(oneWord).map(Told.Resume(_))
    case _ => None

  /** Has the program keep the token, given its lines through `write`. */
  def keeper(write: String => Unit): Keeper = new Keeper:
    def keep(refreshToken: String): Boolean =
      oneWord(refreshToken) && said(s"$KeepWord$refreshToken")
    def forget(): Unit = said("forget"): Unit

    /** A program that no longer reads has gone, and the bot ends with it. */
    private def said(line: String): Boolean =
      try
        write(s"$line\n")
        true
      catch case _: IOException => false

  /** Does what the lines of `in` say until it ends; one that cannot be read has ended. */
  def follow(in: InputStream, signIn: Option[SignIn]): Unit =
    val reader = BufferedReader(InputStreamReader(in, UTF_8))
    try
      Iterator
        .continually(Option(reader.readLine()))
        .takeWhile(_.nonEmpty)
        .flatten
        .flatMap(read)
        .foreach {
          case Told.Resume(token) => signIn.foreach(_.resume(token))
          case Told.NothingKept   => signIn.foreach(_.nothingKept())
          case Told.Kept(yes)     => signIn.foreach(_.kept(yes))
        }
    catch case _: IOException => ()

  private def oneWord(token: String): Boolean =
    token.nonEmpty && !token.exists(c => c.isWhitespace || c.isControl)
