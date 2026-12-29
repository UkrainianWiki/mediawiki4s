package ua.org.wikimedia.mediawiki4s.wikitext.server

import scala.concurrent.duration.Deadline

import ua.org.wikimedia.mediawiki4s.wikitext.api.ApiAnswer

import HttpQuestion.Params

/** Passes reads on to `wiki` (`action=query`, and `paraminfo`, which describes its API), since most
  * clients ask about the wiki before they ask for a page; `own` answers everything else. What a
  * read asks about its user is answered here, as for one who is not logged in, so that nobody sees
  * the address of this server.
  */
final private[server] class PassOn(wiki: AskedWiki, own: Answers) extends Answers:

  import PassOn.*

  export own.refusal

  def answer(params: Params, until: Deadline): ApiAnswer =
    if !Passed.last(params, "action").exists(Reads) || !Passed.isJson(params) then
      own.answer(params, until)
    else
      whyNot(params) match
        case Some(why) => refusal(params, Passed.Unsupported, why)
        case None      => read(params, until)

  /** Why the wiki may not be sent `params`. */
  private def whyNot(params: Params): Option[String] =
    Passed
      .secret(params)
      .map(name => s"$name is not supported here: nobody logs in.")
      .orElse:
        Option.when(!Passed.hasPlainNames(params)):
          "Names of parameters are of letters, digits, _ and - here."
      .orElse:
        val metas = Passed.values(Passed.last(params, "meta").getOrElse(""))
        Option.when(metas.contains(GlobalUser) && !params.exists((name, _) => WhoseGlobal(name))):
          s"$GlobalUser is not supported here without guiuser: nobody logs in."

  private def read(params: Params, until: Deadline): ApiAnswer =
    val metas = Passed.values(Passed.last(params, "meta").getOrElse(""))
    val (here, there) = metas.partition(OfUser.contains)
    if here.isEmpty then wiki.answer(params, until)
    else
      val rest = params.flatMap: (name, value) =>
        if name == "meta" then Option.when(there.nonEmpty)(name -> Passed.joined(there))
        else Option.unless(here.exists(OfUser(_)(name)))(name -> value)
      val isNew = Passed.last(params, "formatversion").exists(NewVersions)
      val answered =
        if rest.exists((name, _) => Asking(name)) then wiki.answer(rest, until)
        else ApiAnswer(ujson.Obj("batchcomplete" -> flag(isNew)), None, Vector.empty)
      if answered.errorCode.isEmpty then
        val query = answered.json.value.getOrElseUpdate("query", ujson.Obj())
        if here.contains(UserInfo) then query(UserInfo) = userInfo(params, isNew)
        if here.contains(Tokens) then query(Tokens) = tokens(params)
      answered

private[server] object PassOn:

  private val Reads = Set("query", "paraminfo")

  private val UserInfo = "userinfo"
  private val Tokens = "tokens"

  /** The modules that are answered here, with the parameters of each. */
  private val OfUser: Map[String, Set[String]] =
    Map(UserInfo -> Set("uiprop", "uiattachedwiki"), Tokens -> Set("type"))

  /** Parameters each of which asks a wiki for something. */
  private val Asking = Set(
    "meta",
    "list",
    "prop",
    "generator",
    "titles",
    "pageids",
    "revids",
    "assert",
    "assertuser",
    "requestid",
    "curtimestamp",
    "responselanginfo"
  )

  /** Tells of the reader, the server's address among it, unless it is told of whom. */
  private val GlobalUser = "globaluserinfo"
  private val WhoseGlobal = Set("guiuser", "guiid")

  /** MediaWiki's own types of tokens. */
  private val TokenTypes =
    Vector("createaccount", "csrf", "login", "patrol", "rollback", "userrights", "watch")

  private val NewVersions = Set("2", "latest")

  /** A flag that is set, as each version of the format writes it. */
  private def flag(isNew: Boolean): ujson.Value = if isNew then ujson.True else ujson.Str("")

  private def userInfo(params: Params, isNew: Boolean): ujson.Obj =
    val props = Passed.values(Passed.last(params, "uiprop").getOrElse(""))
    val told = ujson.Obj("id" -> 0, "name" -> "127.0.0.1", "anon" -> flag(isNew))
    if props.contains("groups") then told("groups") = ujson.Arr("*")
    if props.contains("rights") then told("rights") = ujson.Arr("read")
    told

  /** The token of everybody who is not logged in, with which nothing can be done here. */
  private def tokens(params: Params): ujson.Obj =
    val types = Passed.values(Passed.last(params, "type").getOrElse("csrf"))
    val known = if types.contains("*") then TokenTypes else types.filter(TokenTypes.contains)
    ujson.Obj.from(known.map(name => s"${name}token" -> ujson.Str("+\\")))
