package kots.cache

import cats.data.NonEmptyList
import cats.effect.IO
import cats.syntax.all._
import munit.CatsEffectSuite

import scala.concurrent.duration._

/** Contract for every Cardinality adapter; bind `counter` to run it. */
abstract class CardinalityContract extends CatsEffectSuite {

  def timeToLive: FiniteDuration

  def counter: IO[Cardinality[IO, String, Int]]

  def clocked[A](run: IO[A]): IO[A] = run

  def tolerance: Double

  private val members: NonEmptyList[Int] = NonEmptyList.fromListUnsafe((1 to 10000).toList)

  test("an absent key estimates zero") {
    clocked(counter.flatMap(_.estimate("none"))).assertEquals(0L)
  }

  test("members added twice count once, within the tolerance") {
    clocked {
      counter.flatMap(c => c.add("k", members) *> c.add("k", members) *> c.estimate("k"))
    }.map(n => assert(math.abs(n - 10000L) <= 10000L * tolerance, s"estimate $n"))
  }

  test("keys count apart") {
    clocked {
      counter.flatMap { c =>
        c.add("a", NonEmptyList.of(1, 2, 3)) *> c.add("b", NonEmptyList.of(1)) *>
          (c.estimate("a"), c.estimate("b")).tupled
      }
    }.assertEquals((3L, 1L))
  }

  test("a key past its time-to-live estimates zero") {
    clocked {
      counter.flatMap(c => c.add("k", NonEmptyList.of(1, 2)) *> IO.sleep(timeToLive * 2) *> c.estimate("k"))
    }.assertEquals(0L)
  }

  test("an add restarts the key's time-to-live") {
    clocked {
      counter.flatMap { c =>
        c.add("k", NonEmptyList.of(1)) *> IO.sleep(timeToLive / 2) *> c.add("k", NonEmptyList.of(2)) *>
          IO.sleep(timeToLive * 3 / 4) *> c.estimate("k")
      }
    }.assertEquals(2L)
  }
}
