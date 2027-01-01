package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.nio.file.Path
import java.sql.{Connection, SQLException}

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.Container

/** A tool's own database on the main server of `scripts/replica-container.sh`, where the tests'
  * account has one named `example`.
  */
class ToolsDbContainerSpec extends AnyFlatSpec with Matchers with NeedsReplicaContainer:

  private val UnknownDatabase = 1049

  private def tools: ToolsDb = ToolsDb.fromEnv(ReplicaContainer.tool, Path.of("no-such-folder"))

  private def execute(connection: Connection, sql: String): Unit =
    Using.resource(connection.prepareStatement(sql))(_.execute()): Unit

  "a tool's database" should "keep what is written, with times in UTC" taggedAs Container in:
    val source = tools.dataSource("example")
    Using.resource(source.getConnection): connection =>
      execute(connection, "CREATE OR REPLACE TABLE note (body VARCHAR(50), made TIMESTAMP)")
      Using.resource(connection.prepareStatement("INSERT INTO note VALUES (?, ?)")): insert =>
        insert.setString(1, "Приклад 🦉")
        insert.setString(2, "2026-01-02 03:04:05")
        insert.executeUpdate() shouldBe 1

    Using.resource(source.getConnection): connection =>
      val query = "SELECT body, CHAR_LENGTH(body), UNIX_TIMESTAMP(made) FROM note"
      Using.resource(connection.prepareStatement(query)): statement =>
        val answer = statement.executeQuery()
        answer.next() shouldBe true
        answer.getString(1) shouldBe "Приклад 🦉"
        answer.getInt(2) shouldBe 9
        answer.getLong(3) shouldBe 1767323045L

  it should "be Refused when it is not there, without the account's name" taggedAs Container in:
    val failure = the[SQLException] thrownBy tools.dataSource("missing").getConnection

    failure.getErrorCode shouldBe UnknownDatabase
    failure.getCause shouldBe a[ReplicaError.Refused]
    failure.getMessage should not include tools.databaseName("missing")
