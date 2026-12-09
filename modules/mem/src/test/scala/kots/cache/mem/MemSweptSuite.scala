package kots.cache.mem

import cats.effect.IO
import cats.effect.testkit.TestControl
import kots.cache.{CacheMetrics, Expiry, MetricsProbe}
import munit.CatsEffectSuite

import scala.concurrent.duration._

/** A cache whose dead entries leave on a timer, with no access. */
final class MemSweptSuite extends CatsEffectSuite {

  test("a dead entry is swept with no read or write after it") {
    TestControl.executeEmbed {
      MetricsProbe.make.flatMap { probe =>
        MemCache.expiringSwept[IO, String, Int](Expiry.ttl(1.minute), probe, 10.seconds).use { cache =>
          cache.put("a", 1) *> IO.sleep(59.seconds) *> probe.lifetimes.get.flatMap { before =>
            IO.sleep(15.seconds) *> probe.lifetimes.get.map(after => (before, after))
          }
        }
      }
    }.assertEquals((Nil, List(1.minute)))
  }

  test("a live entry stays and reads back") {
    TestControl.executeEmbed {
      MemCache.expiringSwept[IO, String, Int](Expiry.ttl(1.minute), CacheMetrics.noop[IO], 10.seconds).use { cache =>
        cache.put("a", 1) *> IO.sleep(50.seconds) *> cache.get("a")
      }
    }.assertEquals(Some(1))
  }

  test("the sweep ends with its resource") {
    TestControl.executeEmbed {
      MetricsProbe.make.flatMap { probe =>
        MemCache.expiringSwept[IO, String, Int](Expiry.ttl(1.minute), probe, 10.seconds).allocated.flatMap { case (cache, release) =>
          cache.put("a", 1) *> release *> IO.sleep(5.minutes) *> probe.lifetimes.get
        }
      }
    }.assertEquals(Nil)
  }
}
