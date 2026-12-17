package ua.org.wikimedia.mediawiki4s.examples

/** The README's API help, snippets and request checks. Compiled, never run. */
object ApiHelp:

  def help(): Unit =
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
