package ua.org.wikimedia.mediawiki4s.wikimedia.model

import ua.org.wikimedia.mediawiki4s.api.ApiRequest

/** How far a global account is hidden: CentralAuth's `HIDDEN_LEVEL_LISTS` (`lists`: left out of the
  * lists of accounts) and `HIDDEN_LEVEL_SUPPRESSED` (`suppressed`: the name suppressed on every
  * wiki). An account that is not hidden has no level.
  */
enum HiddenLevel:
  case Lists, Suppressed

/** What `action=setglobalaccountstatus` answered. */
enum GlobalStatusResult:

  /** The call went through: the account's state after it, whether this call changed it or the
    * account was so already. `locked` is always sent (`CentralAuthUser::isLocked`); `hidden` is
    * always sent too, `""` for an account that is not hidden, which reads as `None`.
    */
  case Changed(locked: Boolean, hidden: Option[HiddenLevel])

  /** `config.dryRun`: what would have been sent, with the token unresolved. */
  case DryRun(request: ApiRequest)
