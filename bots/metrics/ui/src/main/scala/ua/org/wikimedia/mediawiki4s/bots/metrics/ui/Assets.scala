package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import ua.org.wikimedia.mediawiki4s.bots.ui.Response

/** The files of the built page. */
trait Assets:

  /** The answer to a GET of `path`, `None` when the page has no such file. */
  def file(path: Vector[String]): Option[Response]
