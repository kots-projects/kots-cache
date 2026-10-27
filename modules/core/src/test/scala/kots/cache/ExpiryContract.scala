package kots.cache

import cats.effect.IO
import cats.syntax.all._
import munit.CatsEffectSuite

import scala.concurrent.duration._

/** Expiry contract for adapters with a time-to-live; bind `expiring` to run it. */
abstract class ExpiryContract extends CatsEffectSuite {

  def timeToLive: FiniteDuration

  def expiring: IO[Cache[IO, String, Int]]

  def clocked[A](run: IO[A]): IO[A] = run

  test("an entry modified every half time-to-live is never absent") {
    clocked {
      expiring.flatMap { c =>
        c.put("a", 0) *> (1 to 6).toList.traverse { i =>
          IO.sleep(timeToLive / 2) *> c.modify("a")(o => (o.map(_ + 1), ())) *> c.get("a").map(_.isDefined)
        }
      }
    }.map(seen => assert(seen.forall(identity), seen))
  }

  test("an entry left alone after a modify expires") {
    clocked {
      expiring.flatMap { c =>
        c.put("a", 0) *> c.modify("a")(o => (o.map(_ + 1), ())) *> IO.sleep(timeToLive * 2) *> c.get("a")
      }
    }.assertEquals(None)
  }
}
