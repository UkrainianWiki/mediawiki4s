package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.session

/** The parameters of `meta=userinfo`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Userinfo
  */
export generated.UserInfoParams

/** Response tier: fixed (`session.UserInfo`).
  *
  * Who the session is and what it may do, in the model of `wiki.session.userInfo`, which answers a
  * logged-in user from the session without a request: this call asks the wiki every time.
  *
  * There is no `UserInfo(params)`: the session's decoder depends on the
  * `uiprop=groups|rights|ratelimits` this call sends. For other props build `UserInfoParams`,
  * prefix its parameters with `meta=userinfo`, and send them with `wiki.request` (the raw tier).
  */
object UserInfo:

  /** `meta=userinfo` with `uiprop=groups|rights|ratelimits`. */
  def apply(): ApiCall[session.UserInfo] =
    ApiCall(session.UserInfo.request)(session.UserInfo.decode)
