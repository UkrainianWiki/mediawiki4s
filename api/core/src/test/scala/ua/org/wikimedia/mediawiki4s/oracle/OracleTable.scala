package ua.org.wikimedia.mediawiki4s.oracle

import Accepted.{Lenient, NoneByValue, OmissionNotSeeded, PresenceNotSeeded}

/** The hand-kept table of accepted differences, by module. An entry names the PHP method that omits
  * or always sends a key, the state the catalogue cannot make, or the reason no unit reads a key;
  * `ResponseOracleSpec` fails on a finding no entry accepts and on an entry that accepts nothing
  * (stale).
  */
object OracleTable:

  /** Keys the module sends that the binding has no field for: the raw tier has them. */
  private val NoField = "no field of the binding reads it: the raw tier has it"

  /** Props of `parse` and `expandtemplates` without fields (api/core/DECISIONS.md). */
  private val PropWithoutFields = "a prop without fields (a known gap): the raw tier has it"

  private val RedirectHit =
    "a hit through a redirect from an engine that reports it, such as CirrusSearch: the stock database engines never do (SqlSearchResult, through RevisionSearchResultTrait::getRedirectTitle, returns null)"
  private val SectionHit =
    "a hit in a section from an engine that reports it, such as CirrusSearch: the stock database engines never do (SqlSearchResult, through RevisionSearchResultTrait::getSectionTitle, returns null)"
  private val TemporaryAccount = "an action of a temporary account (temporary accounts are off)"

  private def unread(module: String, reason: String)(paths: String*): Vector[Accepted] =
    paths.toVector.map(Accepted.Unread(module, _, reason))

  private val expandTemplates: Vector[Accepted] =
    PresenceNotSeeded(
      "expandtemplates",
      "ttl",
      "expandtemplates.ttl",
      "an expansion whose frame has a time to live: only an extension's parser function sets one " +
        "(stock MediaWiki calls PPFrame::setTTL nowhere)"
    ) +: unread("expandtemplates", PropWithoutFields)(
      "expandtemplates.encodedjsconfigvars",
      "expandtemplates.jsconfigvars",
      "expandtemplates.modules",
      "expandtemplates.modulescripts",
      "expandtemplates.modulestyles",
      "expandtemplates.parsetree"
    )

  private val paramInfo: Vector[Accepted] =
    Vector("source", "sourcename", "licensetag", "licenselink").map { key =>
      OmissionNotSeeded(
        "paraminfo",
        "row",
        s"paraminfo.modules[].$key",
        "a module whose source is not known (getModuleSourceInfo null) or has no licence",
        "ApiParamInfo::getModuleInfo"
      )
    } ++ Vector(
      NoneByValue(
        "paraminfo",
        "row",
        "paraminfo.modules[].parameters[].multi",
        "ParamValidator::getParamInfo"
      ),
      NoneByValue(
        "paraminfo",
        "row",
        "paraminfo.modules[].helpurls",
        "ApiParamInfo::getModuleInfo"
      ),
      NoneByValue(
        "paraminfo",
        "row",
        "paraminfo.modules[].templatedparameters[].templatevars",
        "ApiParamInfo::getModuleInfo"
      )
    ) ++ unread("paraminfo", NoField)("paraminfo.modules[].parameters[].info")

  private val parse: Vector[Accepted] =
    val links = "parse.langlinks[]"
    Vector(
      NoneByValue("parse", "pageid", "parse.pageid", "ApiParse::execute"),
      OmissionNotSeeded(
        "parse",
        "langlinks",
        s"$links.url",
        "a language link whose title is not valid",
        "ApiParse::formatLangLinks"
      )
    ) ++ Vector("autonym", "langname").map { key =>
      NoneByValue("parse", "langlinks", s"$links.$key", "ApiParse::formatLangLinks")
    } ++ unread("parse", NoField)("parse.tocdata.extensionData") ++ unread(
      "parse",
      PropWithoutFields
    )(
      "parse.headitems",
      "parse.limitreportdata",
      "parse.modulescripts"
    )

  /** The keys of a revision row that `Revisions` and the modules sharing its rows leave unread: the
    * slot's own size and digest and the slot roles.
    */
  private def slotKeys(module: String, rows: String): Vector[Accepted] =
    unread(module, NoField)(
      s"$rows.roles",
      s"$rows.slots.main.sha1",
      s"$rows.slots.main.sha1hidden",
      s"$rows.slots.main.size"
    )

  private def unknownParent(module: String, rows: String, php: String): Accepted =
    OmissionNotSeeded(
      module,
      "parentid",
      s"$rows.parentid",
      "an imported revision whose parent is not known",
      php
    )

  private val RevisionInfo = "ApiQueryRevisionsBase::extractRevisionInfo"

  private val allDeletedRevisions: Vector[Accepted] =
    val rows = "query.alldeletedrevisions[].revisions[]"
    // The user and comment omissions are seen in the deleted states whose parts are hidden or
    // suppressed (Catalogue.DeletedPartsHidden, DeletedPartsSuppressed).
    Vector(
      unknownParent("query+alldeletedrevisions", rows, RevisionInfo),
      PresenceNotSeeded("query+alldeletedrevisions", "user", s"$rows.temp", TemporaryAccount)
    ) ++
      slotKeys("query+alldeletedrevisions", rows)

  private val allRevisions: Vector[Accepted] =
    val rows = "query.allrevisions[].revisions[]"
    Vector(
      unknownParent("query+allrevisions", rows, RevisionInfo),
      PresenceNotSeeded("query+allrevisions", "user", s"$rows.temp", TemporaryAccount)
    ) ++ slotKeys("query+allrevisions", rows)

  /** The block details and account keys of `users` and `allusers` rows. */
  private def accountKeys(module: String, rows: String)(keys: String*): Vector[Accepted] =
    unread(module, NoField)(keys.map(key => s"$rows.$key")*)

  private val allUsers: Vector[Accepted] =
    NoneByValue(
      "query+allusers",
      "registration",
      "query.allusers[].registration",
      "ApiQueryAllUsers::execute"
    ) +: accountKeys("query+allusers", "query.allusers[]")(
      "attachedlocal",
      "blockanononly",
      "blockedbyid",
      "blockedtimestampformatted",
      "blockexpiryformatted",
      "blockexpiryrelative",
      "blockemail",
      "blocknocreate",
      "blockowntalk",
      "blockpartial",
      "centralids",
      "hidden"
    )

  private val ImageInfo = "ApiQueryImageInfo::getInfo"

  private val imageInfo: Vector[Accepted] =
    val module = "query+imageinfo"
    val rows = "query.pages[].imageinfo[]"
    def omitted(state: String)(labels: (String, String)*): Vector[Accepted] =
      labels.toVector.map { case (label, key) =>
        OmissionNotSeeded(module, label, s"$rows.$key", state, ImageInfo)
      }
    // The user's flags, which the field `user` reads beside the name.
    def flagOfUser(state: String)(keys: String*): Vector[Accepted] =
      keys.toVector.map(key => PresenceNotSeeded(module, "user", s"$rows.$key", state))
    // A hidden old version still sends these four (`getInfo` writes them before it checks what the
    // reader may see), so only a missing file omits them (in 1.47 an old version whose file is
    // missing still sends them while it has a database record, `OldLocalFile::hasDbRecord`); the
    // other keys a missing file omits are seen omitted from the hidden old versions of `old
    // version hidden` and `old version suppressed`.
    omitted("a file version whose file is missing (in 1.47, a version without a database record)")(
      "timestamp" -> "timestamp",
      "bytes" -> "size",
      "width" -> "width",
      "height" -> "height"
    ) ++ Vector("value", "source").map { key =>
      OmissionNotSeeded(
        module,
        "extmetadata",
        s"$rows.extmetadata{}.$key",
        "metadata that an extension adds",
        "FormatMetadata::fetchExtendedMetadata, through the GetExtendedMetadata hook"
      )
    } ++ Vector(NoneByValue(module, "uploadwarning", s"$rows.html", ImageInfo)) ++
      Vector(
        PresenceNotSeeded(module, "pagecount", s"$rows.pagecount", "a file of several pages"),
        PresenceNotSeeded(module, "duration", s"$rows.duration", "a sound or a video")
      ) ++
      flagOfUser("a file uploaded by an IP")("anon") ++
      flagOfUser("a file uploaded by a temporary account (temporary accounts are off)")("temp") ++
      unread(module, NoField)(
        "query.pages[].badfile",
        "query.pages[].imagerepository",
        s"$rows.thumburls",
        s"$rows.suppressed"
      )

  private val info: Vector[Accepted] =
    unread("query+info", NoField)(
      Vector(
        "associatedpage",
        "notificationtimestamp",
        "pagelanguagedir",
        "pagelanguagehtmlcode",
        "preload",
        "readable",
        "subjectid",
        "varianttitles",
        "visitingwatchers",
        "watched",
        "watchers"
      ).map(key => s"query.pages[].$key")*
    )

  private val langLinks: Vector[Accepted] =
    val rows = "query.pages[].langlinks[]"
    Vector(
      OmissionNotSeeded(
        "query+langlinks",
        "url",
        s"$rows.url",
        "a language link whose title is not valid",
        "ApiQueryLangLinks::execute"
      )
    ) ++ Vector("langname", "autonym").map { label =>
      NoneByValue("query+langlinks", label, s"$rows.$label", "ApiQueryLangLinks::execute")
    }

  private val logEvents: Vector[Accepted] =
    Vector(
      PresenceNotSeeded("query+logevents", "user", "query.logevents[].temp", TemporaryAccount)
    )

  private val recentChanges: Vector[Accepted] =
    PresenceNotSeeded(
      "query+recentchanges",
      "user",
      "query.recentchanges[].temp",
      TemporaryAccount
    ) +:
      Vector(
        "newpage" -> "new",
        "redirect" -> "redirect",
        "patrolled" -> "patrolled",
        "unpatrolled" -> "unpatrolled",
        "autopatrolled" -> "autopatrolled"
      ).map { case (label, key) =>
        NoneByValue(
          "query+recentchanges",
          label,
          s"query.recentchanges[].$key",
          "ApiQueryRecentChanges::extractRowInfo"
        )
      }

  private val revisions: Vector[Accepted] =
    val rows = "query.pages[].revisions[]"
    Vector(
      PresenceNotSeeded("query+revisions", "user", s"$rows.temp", TemporaryAccount),
      unknownParent("query+revisions", rows, RevisionInfo)
    ) ++ slotKeys("query+revisions", rows)

  private val search: Vector[Accepted] =
    Vector(
      NoneByValue(
        "query+search",
        "snippet",
        "query.search[].snippet",
        "ApiQuerySearch::getSearchResultData"
      ),
      PresenceNotSeeded(
        "query+search",
        "redirecttitle",
        "query.search[].redirecttitle",
        RedirectHit
      ),
      PresenceNotSeeded(
        "query+search",
        "redirectsnippet",
        "query.search[].redirectsnippet",
        RedirectHit
      ),
      PresenceNotSeeded(
        "query+search",
        "sectiontitle",
        "query.search[].sectiontitle",
        SectionHit
      ),
      PresenceNotSeeded(
        "query+search",
        "sectionsnippet",
        "query.search[].sectionsnippet",
        SectionHit
      ),
      PresenceNotSeeded(
        "query+search",
        "extensiondata",
        "query.search[].extensiondata",
        "a search engine that adds extension data (the stock engine adds none)"
      ),
      PresenceNotSeeded(
        "query+search",
        OracleModules.Answers,
        "query.searchinfo.approximate_totalhits",
        "a search engine whose total is an estimate (the stock engine counts its hits)"
      ),
      OmissionNotSeeded(
        "query+search",
        OracleModules.Answers,
        "query.searchinfo.totalhits",
        "a search engine that does not count its hits (ISearchResultSet::getTotalHits null)",
        "ApiQuerySearch::run"
      )
    )

  private val siteInfo: Vector[Accepted] =
    Vector("name", "url").map { key =>
      OmissionNotSeeded(
        "query+siteinfo",
        "row",
        s"query.extensions[].$key",
        s"an extension registered without a $key",
        "ApiQuerySiteinfo::appendExtensions"
      )
    } ++ Vector("content", "subpages").map { key =>
      NoneByValue(
        "query+siteinfo",
        "row",
        s"query.namespaces{}.$key",
        "ApiQuerySiteinfo::appendNamespaces"
      )
    } ++ Vector(
      NoneByValue(
        "query+siteinfo",
        "row",
        "query.general.maxuploadsize",
        "UploadBase::getMaxUploadSize"
      )
    ) ++ unread("query+siteinfo", NoField)(
      "query.general.allcentralidlookupproviders",
      "query.general.allunicodefixes",
      "query.general.categorycollation",
      "query.general.centralidlookupprovider",
      "query.general.dbtype",
      "query.general.dbversion",
      "query.general.externallinktarget",
      "query.general.fallback",
      "query.general.fallback8bitEncoding",
      "query.general.favicon",
      "query.general.galleryoptions",
      "query.general.imagelimits",
      "query.general.imagewhitelistenabled",
      "query.general.interwikimagic",
      "query.general.invalidusernamechars",
      "query.general.langconversion",
      "query.general.legaltitlechars",
      "query.general.linkconversion",
      "query.general.linkprefix",
      "query.general.linkprefixcharset",
      "query.general.linktrail",
      "query.general.logo",
      "query.general.magiclinks",
      "query.general.mainpageisdomainroot",
      "query.general.maxarticlesize",
      "query.general.nofollowdomainexceptions",
      "query.general.nofollowlinks",
      "query.general.nofollownsexceptions",
      "query.general.phpsapi",
      "query.general.phpversion",
      "query.general.readonly",
      "query.general.rtl",
      "query.general.script",
      "query.general.servername",
      "query.general.thumblimits",
      "query.general.time",
      "query.general.timeoffset",
      "query.general.titleconversion",
      "query.general.uploadsenabled",
      "query.general.variantarticlepath",
      "query.general.writeapi",
      "query.extensions[].author",
      "query.extensions[].descriptionmsg",
      "query.extensions[].license",
      "query.extensions[].license-name",
      "query.extensions[].namemsg",
      "query.interwikimap[].api",
      "query.interwikimap[].bcp47",
      "query.namespaces{}.namespaceprotection",
      "query.namespaces{}.nonincludable"
    )

  private val fileRepoInfo: Vector[Accepted] =
    unread("query+filerepoinfo", NoField)(
      Vector("canUpload", "favicon", "initialCapital", "rootUrl", "scriptDirUrl")
        .map(key => s"query.repos[].$key")*
    )

  private val ContribRow = "ApiQueryUserContribs::extractRowInfo"

  private val userContribs: Vector[Accepted] =
    val module = "query+usercontribs"
    val rows = "query.usercontribs[]"
    Vector(
      unknownParent(module, rows, ContribRow),
      OmissionNotSeeded(
        module,
        "bytes",
        s"$rows.size",
        "a revision without a recorded length",
        ContribRow
      ),
      OmissionNotSeeded(
        module,
        "sizediff",
        s"$rows.sizediff",
        "a revision without a recorded length, or without a recorded parent (rev_len or " +
          "rev_parent_id null; a parent of unknown length counts as 0 and the key is sent)",
        ContribRow
      ),
      NoneByValue(module, "userid", s"$rows.userid", ContribRow),
      NoneByValue(module, "newpage", s"$rows.new", ContribRow),
      NoneByValue(module, "top", s"$rows.top", ContribRow)
    ) ++ unread(module, NoField)(
      s"$rows.autopatrolled",
      s"$rows.parsedcomment",
      s"$rows.patrolled",
      s"$rows.suppressed",
      s"$rows.texthidden",
      s"$rows.userhidden"
    )

  private val userInfo: Vector[Accepted] =
    Vector("groups", "rights").map { key =>
      NoneByValue(
        "query+userinfo",
        "row",
        s"query.userinfo.$key",
        "ApiQueryUserInfo::getCurrentUserInfo"
      )
    } ++ Vector(
      PresenceNotSeeded("query+userinfo", "row", "query.userinfo.temp", TemporaryAccount)
    ) ++ Vector("hits", "seconds").map { key =>
      Lenient(
        "query+userinfo",
        "row",
        s"query.userinfo.ratelimits{}{}.$key",
        "session.UserInfo: \"The rate limits are read leniently on purpose, although " +
          "ApiQueryUserInfo::getRateLimits always sends hits and seconds for every limit it " +
          "lists: this decoder runs on every login and every userInfo, so one malformed limit " +
          "must not break the session.\""
      )
    }

  private val users: Vector[Accepted] =
    accountKeys("query+users", "query.users[]")(
      "attachedlocal",
      "blockanononly",
      "blockedbyid",
      "blockedtimestampformatted",
      "blockemail",
      "blocknocreate",
      "blockowntalk",
      "blockpartial",
      "cancreate",
      "cancreateerror",
      "centralids",
      "groupmemberships",
      "hidden"
    )

  /** The names of the titles are read as for every query (`TitleMap`). */
  private val categoryInfo: Vector[Accepted] = Vector(
    PresenceNotSeeded(
      "query+categoryinfo",
      OracleModules.ByNames,
      "query.converted",
      "a title found in another variant of the wiki's language, which has none here"
    ),
    PresenceNotSeeded(
      "query+categoryinfo",
      OracleModules.ByNames,
      "query.redirects",
      "a request with redirects=1, which CategoryInfo.byNames does not send"
    )
  ) ++ unread(
    "query+categoryinfo",
    "TitleMap reads it, but only a true one, of a title that the server had to encode, changes what it gives"
  )("query.normalized[].fromencoded")

  val entries: Vector[Accepted] =
    Vector(
      categoryInfo,
      expandTemplates,
      paramInfo,
      parse,
      allDeletedRevisions,
      allRevisions,
      allUsers,
      imageInfo,
      info,
      langLinks,
      logEvents,
      recentChanges,
      revisions,
      search,
      siteInfo,
      fileRepoInfo,
      userContribs,
      userInfo,
      users,
      unread("query+images", "the namespace is always that of files")(
        "query.pages[].images[].ns"
      )
    ).flatten
