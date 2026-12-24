package ua.org.wikimedia.mediawiki4s.bots.topics.cli

/** The entry point of the topics tool. It has no command yet and only prints its usage, to the
  * standard error.
  */
object Main:

  private val Usage = "usage: topics (no command yet)"

  def main(args: Array[String]): Unit = System.err.print(Usage + "\n")
