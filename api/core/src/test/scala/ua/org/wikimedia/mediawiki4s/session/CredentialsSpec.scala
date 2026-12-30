package ua.org.wikimedia.mediawiki4s.session

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.session.Credentials.{Account, BotPassword, OAuth2}

class CredentialsSpec extends AnyFlatSpec with Matchers:

  private val user = "MEDIAWIKI4S_BOT_USER" -> "ExampleAdmin@ExampleBot"
  private val password = "MEDIAWIKI4S_BOT_PASSWORD" -> "not-a-real-password"
  private val token = "MEDIAWIKI4S_OAUTH2_TOKEN" -> "example-access-token"
  private val accountUser = "MEDIAWIKI4S_ACCOUNT_USER" -> "ExampleAdmin"
  private val accountPassword = "MEDIAWIKI4S_ACCOUNT_PASSWORD" -> "not-a-real-password"

  "Credentials.from" should "prefer a complete bot password, then the OAuth 2 token" in {
    Credentials.from(Map(user, password, token)) shouldBe
      Some(BotPassword("ExampleAdmin@ExampleBot", "not-a-real-password"))
    Credentials.from(Map(token)) shouldBe Some(OAuth2("example-access-token"))
    Credentials.from(Map(user, token)) shouldBe Some(OAuth2("example-access-token"))
    Credentials.from(
      Map("MEDIAWIKI4S_BOT_USER" -> "x", "MEDIAWIKI4S_BOT_PASSWORD" -> "  ")
    ) shouldBe None
    Credentials.from(Map.empty) shouldBe None
  }

  it should "read an account password after the bot password and the OAuth 2 token" in {
    Credentials.from(Map(accountUser, accountPassword)) shouldBe
      Some(Account("ExampleAdmin", "not-a-real-password"))
    Credentials.from(Map(user, password, accountUser, accountPassword)) shouldBe
      Some(BotPassword("ExampleAdmin@ExampleBot", "not-a-real-password"))
    Credentials.from(Map(token, accountUser, accountPassword)) shouldBe
      Some(OAuth2("example-access-token"))
    Credentials.from(Map(accountUser)) shouldBe None
    Credentials.from(Map(accountPassword)) shouldBe None
    Credentials.from(
      Map("MEDIAWIKI4S_ACCOUNT_USER" -> " ExampleAdmin\n", "MEDIAWIKI4S_ACCOUNT_PASSWORD" -> "\t")
    ) shouldBe None
    Credentials.from(
      Map(
        "MEDIAWIKI4S_ACCOUNT_USER" -> " ExampleAdmin\n",
        "MEDIAWIKI4S_ACCOUNT_PASSWORD" -> "not-a-real-password\r\n"
      )
    ) shouldBe Some(Account("ExampleAdmin", "not-a-real-password"))
  }

  it should "treat a blank value as unset" in {
    Credentials.from(Map(user, "MEDIAWIKI4S_BOT_PASSWORD" -> "", token)) shouldBe
      Some(OAuth2("example-access-token"))
    Credentials.from(Map("MEDIAWIKI4S_BOT_USER" -> " ", password)) shouldBe None
    Credentials.from(Map("MEDIAWIKI4S_OAUTH2_TOKEN" -> "\t")) shouldBe None
  }

  it should "trim the user, the password and the token" in {
    Credentials.from(
      Map(
        "MEDIAWIKI4S_BOT_USER" -> " ExampleAdmin@ExampleBot\n",
        "MEDIAWIKI4S_BOT_PASSWORD" -> "not-a-real-password\n"
      )
    ) shouldBe Some(BotPassword("ExampleAdmin@ExampleBot", "not-a-real-password"))
    Credentials.from(Map("MEDIAWIKI4S_OAUTH2_TOKEN" -> "\texample-access-token\r\n")) shouldBe
      Some(OAuth2("example-access-token"))
  }

  "Credentials" should "never print a secret" in {
    BotPassword("ExampleAdmin@ExampleBot", "not-a-real-password").toString shouldBe
      "BotPassword(ExampleAdmin@ExampleBot, ***)"
    OAuth2("example-access-token").toString shouldBe "OAuth2(***)"
    Account("ExampleAdmin", "not-a-real-password").toString shouldBe "Account(ExampleAdmin, ***)"
    s"${Option(Account("ExampleAdmin", "not-a-real-password"))}" should
      not include "not-a-real-password"
    s"${Option(OAuth2("example-access-token"))}" should not include "example-access-token"
    s"${List(BotPassword("ExampleAdmin@ExampleBot", "not-a-real-password"))}" should
      not include "not-a-real-password"
  }
