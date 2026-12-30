package ua.org.wikimedia.mediawiki4s.bots.ui

import java.net.{ConnectException, Socket, URI}
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}

import scala.concurrent.duration.*
import scala.jdk.CollectionConverters.*
import scala.jdk.OptionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ServerSpec extends AnyFlatSpec with Matchers:

  private val routes: Int => Routes = port =>
    new Routes:
      def apply(request: Request): Response =
        request.path match
          case Vector("fail") => throw IllegalStateException("a secret detail")
          case Vector("echo") =>
            val kind = request.contentType.getOrElse("")
            Response.asset(kind, request.body.toArray)
          case Vector("path", named) => Response.html(200, named)
          case _                     => Response.html(200, s"<p>port $port</p>")
      def allowed(path: Vector[String]): Vector[Method] = Method.values.toVector

  private val answerMillis = 10000
  private val statusLine = "HTTP/1.1 404"
  private val idle = 300.millis

  private def serving[A](test: (Server, HttpClient) => A): A =
    servingWith(_ => ())(test)

  private def servingWith[A](failed: Throwable => Unit)(test: (Server, HttpClient) => A): A =
    val server = Server.start(routes, failed)
    val client = HttpClient.newHttpClient()
    try test(server, client)
    finally
      client.close()
      server.stop()

  private def get(client: HttpClient, address: URI): HttpResponse[String] =
    client.send(HttpRequest.newBuilder(address).build(), BodyHandlers.ofString(UTF_8))

  private def sending(
      client: HttpClient,
      method: String,
      address: URI,
      body: Array[Byte]
  ): HttpResponse[Array[Byte]] =
    val request = HttpRequest
      .newBuilder(address)
      .header("Content-Type", "application/json")
      .method(method, BodyPublishers.ofByteArray(body))
      .build()
    client.send(request, BodyHandlers.ofByteArray)

  private def guarded(response: HttpResponse[?]): Unit =
    val headers = response.headers
    headers.firstValue("Cache-Control").toScala shouldBe Some("no-store")
    headers.firstValue("X-Content-Type-Options").toScala shouldBe Some("nosniff")
    headers.firstValue("Referrer-Policy").toScala shouldBe Some("no-referrer")

  "Server" should "listen on 127.0.0.1 under an address with a token of 32 hex digits" in {
    serving { (server, _) =>
      server.address.getScheme shouldBe "http"
      server.address.getHost shouldBe "127.0.0.1"
      server.address.getPath should fullyMatch regex "/[0-9a-f]{32}/"
    }
  }

  it should "make another token each time" in {
    val first = serving((server, _) => server.address.getPath)
    val second = serving((server, _) => server.address.getPath)
    first should not be second
  }

  it should "answer its own address with the routes' page, given the port" in {
    serving { (server, client) =>
      val response = get(client, server.address)
      response.statusCode shouldBe 200
      response.headers.firstValue("Content-Type").toScala shouldBe Some("text/html; charset=utf-8")
      response.body shouldBe s"<p>port ${server.address.getPort}</p>"
      guarded(response)
    }
  }

  it should "send its address without the closing slash to the address with it" in {
    serving { (server, client) =>
      val path = server.address.getPath
      val response = get(client, server.address.resolve(path.dropRight(1)))
      response.statusCode shouldBe 303
      response.headers.firstValue("Location").toScala shouldBe Some(path)
      guarded(response)
    }
  }

  it should "answer 404 for the same address without the token" in {
    serving { (server, client) =>
      val response = get(client, server.address.resolve("/"))
      response.statusCode shouldBe 404
      guarded(response)
    }
  }

  it should "answer 421 for another Host" in {
    serving { (server, _) =>
      val socket = Socket(server.address.getHost, server.address.getPort)
      val answer =
        try
          val request = s"GET ${server.address.getPath} HTTP/1.1\r\n" +
            "Host: evil.example\r\nConnection: close\r\n\r\n"
          socket.getOutputStream.write(request.getBytes(ISO_8859_1))
          String(socket.getInputStream.readAllBytes, ISO_8859_1)
        finally socket.close()
      answer should startWith("HTTP/1.1 421")
      answer.toLowerCase should include("cache-control: no-store")
      answer.toLowerCase should include("x-content-type-options: nosniff")
      answer.toLowerCase should include("referrer-policy: no-referrer")
    }
  }

  it should "take a body of MaxBody and refuse a larger one with 413, for a POST and a PUT" in {
    serving { (server, client) =>
      val echo = server.address.resolve("echo")
      val whole = Array.fill(Server.MaxBody)('x'.toByte)
      for method <- Vector("POST", "PUT") do
        sending(client, method, echo, whole).statusCode shouldBe 200
        val refused = sending(client, method, echo, whole :+ 'x'.toByte)
        refused.statusCode shouldBe 413
        String(refused.body, UTF_8) shouldBe "the request is too large: the limit is 1048576 bytes"
        guarded(refused)
    }
  }

  it should "give the routes a PUT's JSON body byte for byte, with its content type" in {
    serving { (server, client) =>
      val body = "{\"reason\":\"причина\"}".getBytes(UTF_8)
      val response = sending(client, "PUT", server.address.resolve("echo"), body)
      response.statusCode shouldBe 200
      response.body shouldBe body
      response.headers.firstValue("Content-Type").toScala shouldBe Some("application/json")
    }
  }

  it should "answer 404 without the token before it reads the body" in {
    serving { (server, _) =>
      val socket = Socket(server.address.getHost, server.address.getPort)
      // A body larger than MaxBody is announced and never sent: read first, it would hold the answer.
      socket.setSoTimeout(answerMillis)
      val answer =
        try
          val request = s"POST /count HTTP/1.1\r\nHost: ${server.address.getAuthority}\r\n" +
            s"Content-Length: ${(Server.MaxBody + 1).toString}\r\nConnection: close\r\n\r\n"
          socket.getOutputStream.write(request.getBytes(ISO_8859_1))
          socket.getOutputStream.flush()
          String(socket.getInputStream.readNBytes(statusLine.length), ISO_8859_1)
        finally socket.close()
      answer shouldBe statusLine
    }
  }

  it should "answer 500 without the failure's detail and keep serving" in {
    serving { (server, client) =>
      val response = get(client, server.address.resolve("fail"))
      response.statusCode shouldBe 500
      response.body shouldBe "the bot could not answer this request"
      guarded(response)
      get(client, server.address).statusCode shouldBe 200
    }
  }

  it should "give the handler's failure to its sink, and still answer 500" in {
    val failures = ConcurrentLinkedQueue[Throwable]()
    servingWith(failures.add(_): Unit) { (server, client) =>
      get(client, server.address.resolve("fail")).statusCode shouldBe 500
      get(client, server.address).statusCode shouldBe 200
    }
    failures.asScala.toVector.map(_.getMessage) shouldBe Vector("a secret detail")
  }

  it should "answer 500 when its sink fails too" in {
    servingWith(_ => throw IllegalStateException("the sink")) { (server, client) =>
      get(client, server.address.resolve("fail")).statusCode shouldBe 500
    }
  }

  it should "not hold up the bot's own threads with requests whose rest never comes" in {
    serving { (server, _) =>
      val (host, port) = (server.address.getHost, server.address.getPort)
      val head = s"POST ${server.address.getPath}echo HTTP/1.1\r\nHost: $host:$port\r\n"
      withClue("in the head: ")(StalledClients.leaveRunning(host, port, head) shouldBe true)
      val body = s"${head}Content-Length: 10\r\n\r\n12345"
      withClue("in the body: ")(StalledClients.leaveRunning(host, port, body) shouldBe true)
    }
  }

  it should "let a client go that stops in the middle of a body, and keep no other waiting" in {
    val server = Server.start(routes, _ => (), idle)
    try
      val at = server.address
      val beginning = s"POST ${at.getPath}echo HTTP/1.1\r\nHost: ${at.getAuthority}\r\n" +
        "Content-Length: 10\r\n\r\n12345"
      val (said, answered) = StalledClients.letGo(at.getHost, at.getPort, beginning) {
        Using.resource(HttpClient.newHttpClient())(client => get(client, at).statusCode)
      }
      answered shouldBe 200
      said should startWith("HTTP/1.1 408")
      said should endWith("the rest of the request did not come")
    finally server.stop()
  }

  it should "refuse a body as soon as it is too large, also from a client that then stops" in {
    val server = Server.start(routes, _ => (), idle)
    try
      val at = server.address
      val beginning = s"POST ${at.getPath}echo HTTP/1.1\r\nHost: ${at.getAuthority}\r\n" +
        s"Content-Length: ${(Server.MaxBody + 10).toString}\r\n\r\n" + "x" * (Server.MaxBody + 1)
      StalledClients.letGo(at.getHost, at.getPort, beginning)(()).head should
        startWith("HTTP/1.1 413")
    finally server.stop()
  }

  it should "let a client go that stops in the middle of the head" in {
    val server = Server.start(routes, _ => (), idle)
    try
      val at = server.address
      val beginning = s"GET ${at.getPath} HTTP/1.1\r\nHost: "
      StalledClients.letGo(at.getHost, at.getPort, beginning)(())
      succeed
    finally server.stop()
  }

  it should "take longer over an answer than a client may be silent" in {
    val slow = new Routes:
      def apply(request: Request): Response =
        Thread.sleep(idle.toMillis * 3)
        Response.html(200, "at last")
      def allowed(path: Vector[String]): Vector[Method] = Method.values.toVector
    val server = Server.start(_ => slow, _ => (), idle)
    try
      // A client each: a connection used again may be closed for its silence between the requests.
      Using.resource(HttpClient.newHttpClient()): client =>
        get(client, server.address).body shouldBe "at last"
      Using.resource(HttpClient.newHttpClient()): client =>
        val posted = sending(client, "POST", server.address, "{}".getBytes(UTF_8))
        String(posted.body, UTF_8) shouldBe "at last"
    finally server.stop()
  }

  it should "leave the path to the guard, an encoded slash and a broken code too" in {
    serving { (server, client) =>
      val slash = get(client, URI.create(s"${server.address}path/a%2Fb%3B%25"))
      slash.statusCode shouldBe 200
      slash.body shouldBe "a/b;%"
      get(client, URI.create(s"${server.address}path/%FF")).statusCode shouldBe 400
      val broken = StalledClients.answer(
        server.address.getHost,
        server.address.getPort,
        s"GET ${server.address.getPath}path/%zz HTTP/1.1\r\nHost: ${server.address.getAuthority}\r\n" +
          "Connection: close\r\n\r\n"
      )
      broken should startWith("HTTP/1.1 400")
    }
  }

  it should "say nothing of itself to what is no request" in {
    serving { (server, _) =>
      val answer = StalledClients.answer(
        server.address.getHost,
        server.address.getPort,
        s"GET ${server.address.getPath} HTTP/1.1\r\n\r\n"
      )
      answer should startWith("HTTP/1.1 400")
      answer should endWith("the bot could not read this request")
      answer.toLowerCase should (include("cache-control: no-store") and not include "jetty")
    }
  }

  it should "take the cookies that a browser has of the computer's other servers" in {
    serving { (server, client) =>
      val request = HttpRequest
        .newBuilder(server.address)
        .header("Cookie", s"example=${"x" * 20000}")
        .build()
      client.send(request, BodyHandlers.discarding).statusCode shouldBe 200
    }
  }

  it should "neither wait for a request in work when stopped nor interrupt it" in {
    val (begun, goOn, ended) = (CountDownLatch(1), CountDownLatch(1), CountDownLatch(1))
    val working = new Routes:
      def apply(request: Request): Response =
        begun.countDown()
        goOn.await()
        ended.countDown()
        Response.html(200, "too late")
      def allowed(path: Vector[String]): Vector[Method] = Method.values.toVector
    val server = Server.start(_ => working, _ => ())
    Using.resource(Socket(server.address.getHost, server.address.getPort)) { client =>
      val request =
        s"GET ${server.address.getPath} HTTP/1.1\r\nHost: ${server.address.getAuthority}\r\n\r\n"
      client.getOutputStream.write(request.getBytes(ISO_8859_1))
      begun.await(answerMillis, TimeUnit.MILLISECONDS) shouldBe true
      // It would not come back while the request waits.
      server.stop()
      ended.getCount shouldBe 1
      goOn.countDown()
      ended.await(answerMillis, TimeUnit.MILLISECONDS) shouldBe true
    }
  }

  it should "stop whole on an interrupted thread, which stays interrupted" in {
    val server = Server.start(routes, _ => ())
    Thread.currentThread.interrupt()
    server.stop()
    Thread.interrupted() shouldBe true
    a[ConnectException] should be thrownBy Socket(server.address.getHost, server.address.getPort)
  }

  it should "free the port when stopped" in {
    val server = Server.start(routes, _ => ())
    server.stop()
    a[ConnectException] should be thrownBy Socket(server.address.getHost, server.address.getPort)
  }
