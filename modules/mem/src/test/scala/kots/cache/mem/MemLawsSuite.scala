package kots.cache.mem

import cats.effect.IO
import kots.cache.{Cache, CacheLaws, Expiry}

import scala.concurrent.duration._

final class MemOfLawsSuite extends CacheLaws {
  def fresh: IO[Cache[IO, String, Int]] = MemCache.of[IO, String, Int]
}

final class MemBoundedLawsSuite extends CacheLaws {
  def fresh: IO[Cache[IO, String, Int]] = MemCache.bounded[IO, String, Int](10000)
}

final class MemExpiringLawsSuite extends CacheLaws {
  def fresh: IO[Cache[IO, String, Int]] = MemCache.expiring[IO, String, Int](Expiry.ttl(1.hour))
}
