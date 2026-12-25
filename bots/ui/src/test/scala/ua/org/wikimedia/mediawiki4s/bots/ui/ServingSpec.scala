package ua.org.wikimedia.mediawiki4s.bots.ui

import java.io.{
  ByteArrayInputStream,
  ByteArrayOutputStream,
  IOException,
  InputStream,
  OutputStream,
  PipedInputStream,
  PipedOutputStream,
  PrintStream
}
import java.net.{InetAddress, Socket, URI}
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.{CompletableFuture, ConcurrentLinkedQueue, CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger

import scala.jdk.CollectionConverters.*
import scala.util.Try

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ServingSpec extends AnyFlatSpec with Matchers:

  private val WaitSeconds = 30L
  private val IdleMillis = 300L

  private val routes: Routes = new Routes:
    def apply(request: Request): Response = Response.html(200, "<p>page</p>")
    def allowed(path: Vector[String]): Vector[Method] = Vector(Method.Get)

  /** A bot that serves over `in` in a thread of its own, its process's end being [[exit]]. */
  private final class Fixture(browser: Boolean, in: InputStream):
    private val bytes = ByteArrayOutputStream()
    private val hooks = ConcurrentLinkedQueue[() => Unit]()
    private val waiting = CountDownLatch(1)
    private val opened = ConcurrentLinkedQueue[URI]()
    val closed: AtomicInteger = AtomicInteger(0)

    private val surroundings = Serving.Surroundings(
      in,
      PrintStream(bytes, true, UTF_8),
      opened.add(_): Unit,
      hook =>
        hooks.add(hook): Unit
        waiting.countDown()
    )
    private val started = CompletableFuture[Server]()
    private val ended = CompletableFuture.supplyAsync(() =>
      Serving.run(browser, surroundings, () => closed.incrementAndGet(): Unit) { open =>
        val server = Server.start(_ => routes, _ => ())
        open(server.address)
        started.complete(server): Unit
        server
      }
    )

    def address: URI = started.get(WaitSeconds, TimeUnit.SECONDS).address
    def printed: String = bytes.toString(UTF_8)
    def browsed: Vector[URI] = opened.asScala.toVector

    /** What a signal does to the process. */
    def exit(): Unit =
      waiting.await(WaitSeconds, TimeUnit.SECONDS) shouldBe true
      hooks.asScala.foreach(_())

    def end(): Boolean = ended.get(WaitSeconds, TimeUnit.SECONDS)
    def hasEnded: Boolean = ended.isDone
    def listens: Boolean =
      Try(Socket(InetAddress.getByName(address.getHost), address.getPort).close()).isSuccess

  "Serving without a browser" should "print the address alone and stop as the input ends" in {
    val writer = PipedOutputStream()
    val bot = Fixture(browser = false, PipedInputStream(writer))
    val address = bot.address
    writer.write("ignored\n".getBytes(UTF_8))
    writer.flush()
    Thread.sleep(IdleMillis)
    bot.hasEnded shouldBe false
    bot.listens shouldBe true
    writer.close()
    bot.end() shouldBe true
    bot.printed shouldBe s"$address\n"
    bot.browsed shouldBe empty
    bot.listens shouldBe false
    bot.closed.get shouldBe 1
  }

  it should "give the input to what reads it, and stop what was started, once that has ended" in {
    val told = ConcurrentLinkedQueue[String]()
    val in = ByteArrayInputStream("a line\n".getBytes(UTF_8))
    val surroundings =
      Serving.Surroundings(in, PrintStream(ByteArrayOutputStream()), _ => (), _ => ())
    val read = (input: InputStream) => told.add(String(input.readAllBytes, UTF_8)): Unit
    val close = () => told.add("closed"): Unit
    Serving.run(browser = false, surroundings, read, close) { _ =>
      new Serving.Served:
        def stop(): Unit = told.add("stopped"): Unit
    } shouldBe true
    told.asScala.toVector shouldBe Vector("a line\n", "stopped", "closed")
  }

  it should "take an input that fails as closed" in {
    val broken = new InputStream:
      def read(): Int = throw IOException("bad file descriptor")
    Fixture(browser = false, broken).end() shouldBe true
  }

  it should "stop once when the process ends too" in {
    val bot = Fixture(browser = false, ByteArrayInputStream(Array.emptyByteArray))
    bot.end() shouldBe true
    bot.exit()
    bot.closed.get shouldBe 1
  }

  it should "fail when the address cannot be written" in {
    val full = new OutputStream:
      def write(byte: Int): Unit = throw IOException("no space left")
    val nothing = ByteArrayInputStream(Array.emptyByteArray)
    val surroundings = Serving.Surroundings(nothing, PrintStream(full), _ => (), _ => ())
    an[IOException] should be thrownBy
      Serving.run(browser = false, surroundings, () => ()) { open =>
        open(URI.create("http://127.0.0.1:1/token/"))
        fail("the address was taken for written")
      }
  }

  "Serving with a browser" should "open it, print nothing and outlast its input" in {
    val bot = Fixture(browser = true, ByteArrayInputStream(Array.emptyByteArray))
    val address = bot.address
    bot.browsed shouldBe Vector(address)
    Thread.sleep(IdleMillis)
    bot.hasEnded shouldBe false
    bot.listens shouldBe true
    bot.exit()
    bot.end() shouldBe false
    bot.printed shouldBe empty
    bot.listens shouldBe false
    bot.closed.get shouldBe 1
  }
