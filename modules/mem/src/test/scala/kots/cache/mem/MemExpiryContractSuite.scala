package kots.cache.mem

import cats.effect.IO
import cats.effect.testkit.TestControl
import kots.cache.{Cache, Expiry, ExpiryContract}

import scala.concurrent.duration._

final class MemExpiryContractSuite extends ExpiryContract {
  def timeToLive: FiniteDuration = 1.minute
  def expiring: IO[Cache[IO, String, Int]] = MemCache.expiring[IO, String, Int](Expiry.ttl(timeToLive))
  override def clocked[A](run: IO[A]): IO[A] = TestControl.executeEmbed(run)
}
