package ua.org.wikimedia.mediawiki4s.bots.ui

import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.net.{ConnectException, URI}
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.{CompletableFuture, TimeUnit}

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.LoginFailed
import ua.org.wikimedia.mediawiki4s.session.OAuth2Answer

class RedirectListenerSpec extends AnyFlatSpec with Matchers:

  private val patience = 20.seconds
  private val refusal = OAuth2Answer.Refused(LoginFailed("unauthorized_client", None))

  /** Only `state=ours` is ours. */
  private def read(parameters: Map[String, String]): OAuth2Answer =
    if parameters.contains("error") then refusal
    else if parameters.get("state").contains("ours") then OAuth2Answer.Code(parameters("code"))
    else OAuth2Answer.NotOurs

  private def listening[A](test: (RedirectListener, HttpClient) => A): A =
    val listener = RedirectListener.open("signed-in")
    val client = HttpClient.newHttpClient()
    try test(listener, client)
    finally
      client.close()
      listener.close()

  private def awaited(listener: RedirectListener): CompletableFuture[Option[OAuth2Answer]] =
    CompletableFuture.supplyAsync(() => listener.await(read, patience))

  private def result(waiting: CompletableFuture[Option[OAuth2Answer]]): Option[OAuth2Answer] =
    waiting.get(patience.toSeconds, TimeUnit.SECONDS)

  private def get(client: HttpClient, address: String): HttpResponse[String] =
    client.send(HttpRequest.newBuilder(URI.create(address)).build(), BodyHandlers.ofString(UTF_8))

  "The listener" should "be on 127.0.0.1 with the one path of a registered address" in {
    listening { (listener, _) =>
      listener.redirect.toString should fullyMatch regex "http://127\\.0\\.0\\.1:[0-9]+/signed-in"
    }
  }

  it should "not hold up the bot's own threads with requests whose rest never comes" in {
    listening { (listener, _) =>
      val at = listener.redirect.toJavaUri
      StalledClients.leaveRunning(
        at.getHost,
        at.getPort,
        "GET /signed-in HTTP/1.1\r\n"
      ) shouldBe true
    }
  }

  it should "give the code once and answer with a page that repeats none of it" in {
    listening { (listener, client) =>
      val waiting = awaited(listener)
      val address = s"${listener.redirect.toString}?code=example%2Bcode&state=ours"
      val page = get(client, address)
      page.statusCode shouldBe 200
      page.body should include("Go back")
      page.body should not include "example"
      page.headers.firstValue("Cache-Control").orElse("") shouldBe "no-store"
      page.headers.firstValue("Referrer-Policy").orElse("") shouldBe "no-referrer"
      result(waiting) shouldBe Some(OAuth2Answer.Code("example+code"))
      get(client, address).statusCode shouldBe 400
    }
  }

  it should "answer another state 400 and go on waiting" in {
    listening { (listener, client) =>
      val waiting = awaited(listener)
      val address = listener.redirect.toString
      get(client, s"$address?code=forged&state=theirs").statusCode shouldBe 400
      get(client, address).statusCode shouldBe 400
      get(client, s"$address?code=%FF&state=ours").statusCode shouldBe 400
      get(client, s"$address?code=example&state=ours").statusCode shouldBe 200
      result(waiting) shouldBe Some(OAuth2Answer.Code("example"))
    }
  }

  it should "give a refusal and say so" in {
    listening { (listener, client) =>
      val waiting = awaited(listener)
      val page = get(client, s"${listener.redirect.toString}?error=unauthorized_client")
      page.body should include("not approved")
      result(waiting) shouldBe Some(refusal)
    }
  }

  it should "answer nothing but a GET of its path" in {
    listening { (listener, client) =>
      val waiting = awaited(listener)
      val address = listener.redirect.toString
      get(client, s"$address/more?code=a&state=ours").statusCode shouldBe 404
      get(client, address.replace("signed-in", "?code=a&state=ours")).statusCode shouldBe 404
      val post = HttpRequest
        .newBuilder(URI.create(s"$address?code=a&state=ours"))
        .POST(BodyPublishers.ofString("a"))
        .build()
      client.send(post, BodyHandlers.ofString(UTF_8)).statusCode shouldBe 405
      waiting.isDone shouldBe false
    }
  }

  it should "end the wait when it is closed, and listen no more" in {
    listening { (listener, client) =>
      val waiting = awaited(listener)
      listener.close()
      result(waiting) shouldBe None
      a[ConnectException] should be thrownBy get(client, listener.redirect.toString)
    }
  }

  it should "give up when nobody comes" in {
    listening((listener, _) => listener.await(read, 10.millis) shouldBe None)
  }
