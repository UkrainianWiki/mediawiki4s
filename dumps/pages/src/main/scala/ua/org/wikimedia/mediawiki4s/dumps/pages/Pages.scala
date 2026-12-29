package ua.org.wikimedia.mediawiki4s.dumps.pages

/** The pages of a wiki, each with its newest revision, as one file of the dumps gives them
  * ([[PageFile]]) or all files of a run, one after another ([[PageRun]]). Every call reads the
  * files anew, and holds a few MB for each thread and the longest page, never all pages. It is not
  * for callers to implement.
  *
  * What does not read is `DumpError.Damaged`, with the file's name and the id of the last whole
  * page of that file before the damage, when it has one. A packed file that is cut short also loses
  * the pages that end in its last block: about 900 kB of text, more when it repeats itself. A
  * failure to read a file stays the `IOException` it is. What a caller's own function throws
  * reaches the caller as it is. When the caller's thread is interrupted the read ends with an
  * `InterruptedException`, and the thread's interrupt is then cleared. However a read ends, its
  * threads, named `dump-pages-` and a number, have ended before it does.
  */
trait Pages:

  /** Gives `use` every page in the order of the files, on the caller's thread, and gives their
    * number once all was read to its end; other threads unpack it, at most four. When it fails,
    * `use` has been given the pages before the damage.
    */
  def foreach(use: PageText => Unit): Long

  /** Folds every page on `threads` threads, which unpack the file and read its pages, beside the
    * caller's, which reads its bytes, from the disk or the network. The file is cut where a page
    * ends; the pages of each part are folded from a `zero` of its own with `add`, and `join` puts
    * the results together in the file's order. A file without pages gives `zero`. For a result that
    * does not depend on the cuts, joining a `zero` must change nothing.
    *
    * `zero`, `add` and a filter run on several threads at once, so they must not touch what they
    * share; what `zero` makes is one part's alone and may be changed by `add`. `join` runs on the
    * caller's thread, and may change and give back its first argument.
    *
    * The first failure in the file's order is the one thrown. When it fails or is interrupted,
    * `add` is first interrupted and waited for. Fewer threads than one are an
    * `IllegalArgumentException`.
    */
  def fold[A](threads: Int)(zero: => A)(add: (A, PageText) => A, join: (A, A) => A): A

  /** Only the pages that are `wanted`, by what stands before their text, which is then not made
    * into a string. A filter of these pages is asked only about those that this one wants.
    */
  def pages(wanted: PageHead => Boolean): Pages

private[pages] object Pages:

  /** What the names of the threads of a read begin with. */
  val ThreadName: String = "dump-pages-"
