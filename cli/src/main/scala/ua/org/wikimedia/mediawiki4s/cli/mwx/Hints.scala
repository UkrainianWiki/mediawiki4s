package ua.org.wikimedia.mediawiki4s.cli.mwx

/** The tool's own hints after an error the request's parameters do not explain: one line for each
  * of a few common codes, kept small; a code not in the table has none.
  */
private[mediawiki4s] object Hints:

  private val Rights =
    "hint: the account lacks a right or level this needs; mwx whoami shows what it has"
  private val Session =
    "hint: the session is lost or belongs to another account; check the credentials"
  private val Token =
    "hint: the library repaired the token once; a repeat means the session changed"
  private val Retried =
    "hint: the wiki refused for now and the library retried; --trace shows the waits"
  private val Conflict = "hint: the page changed since it was read"
  private val Missing =
    "hint: the page or revision does not exist, or is hidden from this account"

  private val Table: Map[String, String] = Vector(
    Vector("permissiondenied", "protectedpage", "cascadeprotected") -> Rights,
    Vector("assertuserfailed", "assertbotfailed", "assertnameduserfailed") -> Session,
    Vector("badtoken") -> Token,
    Vector("ratelimited", "maxlag", "readonly") -> Retried,
    Vector("editconflict") -> Conflict,
    Vector("missingtitle", "nosuchrevid", "nosuchpageid") -> Missing
  ).flatMap((codes, hint) => codes.map(_ -> hint)).toMap

  /** The hint of an error code, `None` for a code the table lacks. */
  def forCode(code: String): Option[String] = Table.get(code)
