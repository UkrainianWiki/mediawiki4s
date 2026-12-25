package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import ua.org.wikimedia.mediawiki4s.bots.ui.{Account, Keeping}

/** The account above the steps: signing in, waiting for the browser, signed in. */
object AccountPage:

  /** The account's section. While something is awaited it asks for itself again every second, and
    * signed in now and then, since a count or a publication may find the sign-in over.
    */
  def section(account: Account): Html =
    val polling =
      account match
        case _ if awaited(account)        => asking("account", "every 1s")
        case Account.SignedIn(_, keeping) => asking(s"account/${word(keeping)}", "every 5s")
        case _                            => html""
    val shown = account match
      case Account.SignedOut(why) =>
        html"""${why.toVector.map(
            Pages.alert
          )}<p>Sign in only to publish from here; counting needs no account.</p>
${button("sign-in", "Sign in with Wikimedia", "progressive")}"""
      case Account.Waiting(address) =>
        html"""<p>Go on in your browser. If no page opened there, open this address in it:</p>
<div class="cdx-text-input"><input id="sign-in-address" class="cdx-text-input__input" type="text" readonly="readonly" aria-label="The sign-in's address" value="${address.toString}" /></div>
${button("sign-in", "Open the page again", "default")}
${button("sign-in/cancel", "Cancel", "default")}"""
      case Account.Resuming =>
        html"""<p>Checking the kept sign-in.</p>
${button("sign-out", "Sign out", "default")}"""
      case Account.SignedIn(name, keeping) =>
        val lasts = keeping match
          case Keeping.Asked   => "Keeping the sign-in for the next time."
          case Keeping.Kept    => "The sign-in is kept in the system's credential store."
          case Keeping.NotKept => "The sign-in lasts until the program ends."
        html"""<p>Signed in as <strong>$name</strong>. $lasts</p>
${button("sign-out", "Sign out", "default")}"""
    html"""<section id="account"$polling>$shown<div id="account-message"></div></section>
"""

  /** Whether the account is about to change by itself. */
  def awaited(account: Account): Boolean = account match
    case Account.Waiting(_) | Account.Resuming | Account.SignedIn(_, Keeping.Asked) => true
    case _                                                                          => false

  /** What the section shows of `keeping`, in the address it asks for itself with. */
  def word(keeping: Keeping): String = keeping match
    case Keeping.Asked   => "asked"
    case Keeping.Kept    => "kept"
    case Keeping.NotKept => "not-kept"

  val words: Set[String] = Keeping.values.map(word).toSet

  private def asking(address: String, trigger: String): Html =
    html""" hx-get="$address" hx-trigger="$trigger" hx-swap="outerHTML" hx-status:5xx="swap:none""""

  private def button(action: String, text: String, kind: String): Html =
    html"""<form method="post" action="$action" hx-post="$action" hx-target="#account" hx-swap="outerHTML" hx-status:5xx="target:#account-message swap:innerHTML"><button type="submit" class="cdx-button cdx-button--action-$kind">$text</button></form>"""
