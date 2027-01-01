package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import org.apache.jena.sys.JenaSystem

/** Starts Jena once, for whoever uses a class of it to call first.
  *
  * Jena starts itself when one of its classes is first used, and two threads that begin with two
  * such classes can wait for each other for ever. Its own `JenaSystem.init()` does not help the
  * second thread: it returns while the first is still at it. This object is made by one thread, and
  * the others wait until it is.
  */
private[topics] object JenaStart:

  JenaSystem.init()

  /** Returns when Jena has started. */
  def done(): Unit = ()
