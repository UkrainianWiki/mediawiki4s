package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.sql.SQLException

class ReplicaErrorSpec extends AnyFlatSpec with Matchers:

  private val About = "the revision table"
  private val Host = "ukwiki.analytics"

  private def read(code: Int, state: String, started: Boolean): ReplicaError =
    val error =
      ReplicaError.of(SQLException("secret text", state, code), About, Host, started)
    error.getMessage should not include "secret text"
    Option(error.getCause) shouldBe None
    error

  "an SQLException" should "read as TimedOut when the query was stopped" in:
    read(1969, "70100", started = false) shouldBe ReplicaError.TimedOut(About)
    read(1317, "70100", started = true) shouldBe ReplicaError.TimedOut(About)

  it should "read as NoTable or NoColumn" in:
    read(1146, "42S02", started = false) shouldBe ReplicaError.NoTable(About)
    read(1356, "HY000", started = false) shouldBe ReplicaError.NoTable(About)
    read(1054, "42S22", started = false) shouldBe ReplicaError.NoColumn(About)

  it should "read a connection's failure as Unreachable before the session is set up, else Lost" in:
    read(-1, "08000", started = false) shouldBe ReplicaError.Unreachable(Host)
    read(2013, "HY000", started = false) shouldBe ReplicaError.Unreachable(Host)
    read(-1, "08S01", started = true) shouldBe ReplicaError.Lost(About)
    read(2013, "HY000", started = true) shouldBe ReplicaError.Lost(About)

  it should "read a killed connection as a lost one" in:
    read(1927, "70100", started = false) shouldBe ReplicaError.Unreachable(Host)
    read(1927, "70100", started = true) shouldBe ReplicaError.Lost(About)

  it should "read anything else as Refused with the code and state" in:
    read(1045, "28000", started = false) shouldBe ReplicaError.Refused(About, 1045, "28000")
    read(1226, "42000", started = false) shouldBe ReplicaError.Refused(About, 1226, "42000")
    read(9999, "HY000", started = true) shouldBe ReplicaError.Refused(About, 9999, "HY000")

  it should "be read without a state" in:
    ReplicaError.of(SQLException("secret text"), About, Host, started = false) shouldBe
      ReplicaError.Refused(About, 0, "")
