package ua.org.wikimedia.mediawiki4s.bots.popular.ui

/** Codex's icons the page draws, as the path data of their 20 by 20 view box. They come from the
  * npm package `@wikimedia/codex-icons` 2.9.0 (MIT), as `assets/NOTICE.md` records.
  */
object Icons:

  /** The view box every icon is drawn in. */
  val ViewBox: String = "0 0 20 20"

  /** `cdxIconAlert`: a warning triangle. */
  val Alert: String = "M9.5 1h1L19 17.2V19H1v-1.8zM9 7v6h2V7zm0 8v2h2v-2z"

  /** `cdxIconHelpNotice`: a question mark in a circle, its two paths as one. */
  val Help: String =
    "M11 15.5H9v-2h2zm-1-11c1.015 0 1.787.469 2.283 1.074.473.576.717 1.299.717 1" +
      ".926 0 .68-.174 1.242-.467 1.706-.283.448-.646.753-.933.969-.136.101-.29.208" +
      "-.385.276a3 3 0 00-.215.166v.883H9v-1c0-.645.346-1.08.637-1.347a4 4 0 01.414" +
      "-.327c.139-.1.235-.165.35-.25.212-.16.349-.293.44-.438.083-.13.159-.319.159-" +
      ".638 0-.152-.076-.43-.264-.658A.9.9 0 0010 6.5c-.282 0-.518.133-.714.375C9.0" +
      "66 7.146 9 7.43 9 7.5H7c0-.611.28-1.327.733-1.886C8.211 5.026 8.975 4.5 10 4" +
      ".5M10 1a9 9 0 110 18 9 9 0 010-18m0 2a7 7 0 100 14 7 7 0 000-14"
