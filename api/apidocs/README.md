# mediawiki4s-apidocs

[How to depend on it](../../README.md#install).

## API help and request checks

`mediawiki4s-apidocs` holds the facts and code names of every generated module of the five sets, and the API's own help for the modules of `core`, `wikisource` and `assessments`, in English, as it was recorded with the snapshots; it reads them without asking a wiki. The `wikibase` and `wikimedia` sets were recorded before help was kept, so their modules have no help text and no examples. It also writes a request as Scala code over the generated classes, and checks a request against the recorded parameters, before it is sent or after the wiki refused it.

```scala
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.apidocs.{ApiDocs, Explain, Snippet, SnippetOptions}

val docs = ApiDocs()
docs.module("query+categorymembers").foreach { module =>
  println(s"${module.className}: ${module.description.fold("")(_.plain)}")
  module.parameter("cmtype").flatMap(_.enumeration).foreach(e => println(e.values.map(_.wire)))
}

// a raw request, written as code over the generated classes and checked before it is sent
val request = ApiRequest(
  "query",
  "list" -> ParamValue.Single("categorymembers"),
  "cmtitel" -> ParamValue.Single("Category:Example files"),
  "cmlimit" -> ParamValue.Single("5000")
)
println(Snippet.render(request, docs, SnippetOptions(comments = true)))
Explain.check(request, docs).foreach(finding => println(finding.summary))

val wiki = Wiki("commons.wikimedia.org")
if Explain.refusals(request, docs).isEmpty then
  try println(wiki.request(request).body)
  catch
    case error: ApiError =>
      println(s"${error.code}: ${error.info}")
      Explain(error, request, docs).causes.foreach(cause => println(cause.summary))
```

`ApiDocs()` gives a `ModuleDoc` per module: its class and setter names, its parameters' facts (kind, limits, values) and its help, as plain text or Markdown. `Snippet.render` writes a request as code over the generated classes, each call commented with its help, and a name it does not know as `.param(…)`. The request above it writes as `QueryParams.meta.request(QueryParams().list(QueryParams.List.Categorymembers).toParams ++ Vector("cmtitel" -> …, "cmlimit" -> …))`: the category, sent as `cmtitle` or `cmpageid`, is the argument of `CategoryMembersParams(PageRef…)`, and a request that sends neither gives the class nothing to build, so its pairs stay as they are. `Explain.check` finds `cmtitel` unknown, with `cmtitle` suggested, and `cmlimit` above its maximum of 500, both `Warned`, because the server ignores the name and lowers the limit; and with `cmtitle` not sent, none of `cmpageid` and `cmtitle`, of which MediaWiki asks for exactly one (a group the probe recorded), which is `Refused`. So `Explain.refusals`, the findings for which the server would refuse the request, has that one, and the request is not sent. Each finding names the parameter as the request sends it and its module (`wireName`, `path`), and `summary` is one line such as `Warned cmtitel (query+categorymembers): unknown parameter; nearest: cmtitle`. The bounds are those of a caller without `apihighlimits`; a bot that has the right passes `Limits.High` (`Explain.check(request, docs, Limits.High)`). `Explain(error, request, docs)` explains an `ApiError` of parameter validation by the same findings, split into likely causes and warnings; the handler prints the error's own code and message first, since an error of another kind (`permissiondenied`) has no findings. Neither a snippet nor a finding shows the value of a password or a token: it is written as `"<redacted>"`.

## Which answers feed which requests

`Links` tells which field of an answer can fill which parameter of a request: an id, a namespace, a title or a user, by the kinds `id-keys.tsv` gives the answers' keys and the generated setters give the parameters. It joins every set of the `ApiDocs` it is given.

```scala
import ua.org.wikimedia.mediawiki4s.apidocs.{ApiDocs, Links}

val links = Links(ApiDocs())
links.feeds("query+logevents", "logid").foreach { link =>
  val inCase = link.to.inCase.fold("")(c => s" in ${c.setter}'s case ${c.name}")
  println(s"${link.to.module} ${link.to.wireName}$inCase")
}
links.fedBy("query", "revids").foreach(link => println(link.from.key.path))
```

A log's `logid` feeds `tag`'s `logid`, and `revisiondelete`'s `ids` only in the case `Logging` of its `items`, which sends `type=logging` beside it (`CaseRef.fixed`); it does not feed `abusefiltercheckmatch`'s `logid`, an abuse log's id. A page's title feeds a category's title only when its namespace is Category (`LinkCondition`). An account's name (`query+users`' `name`) feeds every parameter that takes a user; whoever did something (`user` of `query+recentchanges`) may be an IP address or an imported author too, so a parameter that takes fewer forms is fed on the condition `UserForms`, and `afluser`, which AbuseFilter ignores for an invalid name, on `ValidUserForms`. Every link is on the answer's wiki but one from a global user id (`acrossWikis`). The keys of every answer (`pageid`, `ns`, `revid`, …) are `ApiDocs.sharedAnswerKeys`, and their links have `AnswerSource.Shared`.
