package ua.org.wikimedia.mediawiki4s.codegen

/** The timing of a reader that must be linear: a pathological input is measured against a plain
  * input of its length on the same machine, so the bound follows the machine's speed.
  */
object Timing:

  /** How many times longer than the plain input a pathological one may take, and the slack added
    * for a short run: far above a linear reading, far below a quadratic one at the sizes the specs
    * use.
    */
  val PlainRatio: Double = 20.0
  val SlackSeconds: Double = 1.0
  private val NanosPerSecond = 1e9

  /** What `work` gives, with the seconds it took. */
  def timed[A](work: => A): (A, Double) =
    val started = System.nanoTime()
    val result = work
    (result, (System.nanoTime() - started) / NanosPerSecond)

  /** The seconds a pathological input may take when the plain input took `plainSeconds`. */
  def bound(plainSeconds: Double): Double = PlainRatio * plainSeconds + SlackSeconds
