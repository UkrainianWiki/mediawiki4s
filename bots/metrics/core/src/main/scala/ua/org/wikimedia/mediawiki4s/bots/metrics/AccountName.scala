package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.text.Normalizer
import java.util.Locale

/** Account names as a wiki writes them, so that one account typed two ways is one. */
object AccountName:

  private val DirectionMarks = "[\\x{200E}\\x{200F}\\x{202A}-\\x{202E}\\x{2066}-\\x{2069}]".r
  private val Blanks = "[\\p{Z}\\s_]+".r

  private val Quad = """\d{1,3}(?:\.\d{1,3}){2}\.(?:\d{1,3}|xxx)"""
  private val Group = "[0-9a-fA-F]{0,4}"

  /** An IP address, an old one with its end hidden (`192.0.2.xxx`) included. One of version 6 has
    * all its eight groups, the last two maybe as an address of version 4, or a `::`, so that a time
    * of day is none.
    */
  private val Address =
    (s"$Quad|$Group(?::$Group){7}|$Group(?::$Group){5}:$Quad|" +
      s"(?=.*::)$Group(?::$Group){2,8}(?::$Quad)?").r

  /** A temporary account, `~{year}-{number}`. */
  private val Temporary = """~\d{4}-\d[\d-]*""".r

  /** The name as one account's name is always written: its letters composed (Unicode's NFC, as a
    * wiki keeps its names), no direction marks, one space for each run of spaces and `_`, no
    * `User:` in any case or in a wiki's own language, its first letter a capital; `None` for a
    * blank.
    */
  def normal(name: String): Option[String] =
    val unmarked = DirectionMarks.replaceAllIn(name, "")
    val composed = Normalizer.normalize(unmarked, Normalizer.Form.NFC)
    val spaced = Blanks.replaceAllIn(composed, " ").trim
    val bare = spaced.indexOf(':') match
      case at if at >= 0 && isUserNamespace(spaced.take(at)) => spaced.drop(at + 1).trim
      case _                                                 => spaced
    Option.when(bare.nonEmpty) {
      val first = bare.codePointAt(0)
      Character.toString(Character.toTitleCase(first)) + bare.substring(Character.charCount(first))
    }

  /** Whether `name` is an IP address, which is no account's name. */
  def isAddress(name: String): Boolean = Address.matches(name)

  /** Whether `name` is an IP address or a temporary account's name. */
  def isUnregistered(name: String): Boolean = isAddress(name) || Temporary.matches(name)

  /** Whether `prefix` is what a wiki, in one of the languages used most, calls the user namespace.
    */
  private[metrics] def isUserNamespace(prefix: String): Boolean =
    UserNamespaces(prefix.replace('_', ' ').trim.toLowerCase(Locale.ROOT))

  /** The user namespace's names, in lower case, on the wikis of the languages used most. Neither a
    * file that staff write nor a page's text says how the wiki it means calls its namespaces, so
    * the list is kept by hand; a prefix that is not here stays a part of the name, and a link by it
    * names no account.
    */
  private val UserNamespaces = Set(
    "user",
    "bruger",
    "bruker",
    "brukar",
    "användare",
    "käyttäjä",
    "kasutaja",
    "benutzer",
    "benutzerin",
    "gebruiker",
    "utilisateur",
    "utilisatrice",
    "usuario",
    "usuaria",
    "usuário",
    "usuária",
    "usuário(a)",
    "utilizador",
    "utilizadora",
    "usuari",
    "usuària",
    "utente",
    "utilizator",
    "lankide",
    "wikipedysta",
    "wikipedystka",
    "użytkownik",
    "użytkowniczka",
    "wikipedista",
    "wikipedistka",
    "uživatel",
    "uživatelka",
    "redaktor",
    "redaktorka",
    "szerkesztő",
    "suradnik",
    "suradnica",
    "uporabnik",
    "uporabnica",
    "naudotojas",
    "naudotoja",
    "dalībnieks",
    "dalībniece",
    "kullanıcı",
    "qullanıcı",
    "uzanto",
    "pengguna",
    "thành viên",
    "користувач",
    "користувачка",
    "участник",
    "участница",
    "удзельнік",
    "удзельніца",
    "потребител",
    "корисник",
    "корисница",
    "қатысушы",
    "кулланучы",
    "χρήστης",
    "χρήστρια",
    "მომხმარებელი",
    "մասնակից",
    "משתמש",
    "משתמשת",
    "مستخدم",
    "مستخدمة",
    "کاربر",
    "利用者",
    "用户",
    "用戶",
    "使用者",
    "사용자"
  )
