package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.api.ParamValue

/** A `prop=` module as the query engine sees it. `R` is the row of a found page, `P` the row of a
  * slice: one answer's piece of a page (`fragments`) or a page that does not exist here but is
  * known to the wiki (`PageResult.Known`). A module whose data arrives whole (an array of rows, an
  * object whose absence means something) has `P = R`.
  */
trait PropModule[Name <: String & Singleton, R, P]:
  def name: Name
  def params: Vector[(String, ParamValue)]

  /** The row of a found page, read once from the page's JSON merged over every answer of its batch;
    * it may require a key the server sends for every existing page.
    */
  def decode(page: ujson.Obj): R

  /** The row of a slice; it tolerates the absence of every key. */
  def decodeSlice(page: ujson.Obj): P

  /** Most pages one request should carry for this module; None leaves it to the multi-value limit.
    */
  def pageLimit: Option[Int] = None

  /** Continuation keys of this module that the engine does not follow: when a response's `continue`
    * holds one, the engine drops these declined keys (the module's other keys stay) and marks the
    * module finished for the rest of the batch. Empty for a module whose continuation completes its
    * pages.
    */
  def declinedContinuation: Set[String] = Set.empty
