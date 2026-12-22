package ua.org.wikimedia.mediawiki4s.pageviews

/** How long each benchmark warms up and is measured: enough for steady numbers in about a minute.
  */
object Runs:
  final val Warmups: 3 = 3
  final val Measurements: 5 = 5
  final val Seconds: 2 = 2
