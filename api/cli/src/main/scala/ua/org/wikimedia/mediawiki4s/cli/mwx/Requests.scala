package ua.org.wikimedia.mediawiki4s.cli.mwx

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.modules.ModuleGroup

/** The request the tool sends for an action and its parameters. */
private[mediawiki4s] object Requests:

  /** The request of `action`: as its generated `{Action}Params.toRequest` builds it (from the
    * action's metadata in `facts.modules`: posted, a write and its token type), or, for an action
    * no set knows, a posted write with no token type, so that it runs as a dry run unless confirmed
    * and is refused without credentials.
    */
  def build(action: String, built: Built, facts: Facts): ApiRequest =
    facts.modules.get(action).filter(_.group == ModuleGroup.Action) match
      case Some(meta) => meta.request(built.params, built.files)
      case None       =>
        ApiRequest(action, built.params, built.files, post = true, write = true, token = None)
