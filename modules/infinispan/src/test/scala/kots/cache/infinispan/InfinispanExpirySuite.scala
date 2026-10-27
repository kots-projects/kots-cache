package kots.cache.infinispan

import cats.effect.IO
import kots.cache.{Cache, Codec, ExpiryContract}
import org.infinispan.client.hotrod.DefaultTemplate

import scala.concurrent.duration._

final class InfinispanExpirySuite extends ExpiryContract {

  def timeToLive: FiniteDuration = 2.seconds

  def expiring: IO[Cache[IO, String, Int]] =
    IO {
      val remote = InfinispanTestSupport.manager
        .administration()
        .getOrCreateCache(s"expiry-${java.util.UUID.randomUUID()}", DefaultTemplate.DIST_SYNC)
        .asInstanceOf[org.infinispan.client.hotrod.RemoteCache[String, String]]
      InfinispanCache.of[IO, String, Int](remote, Codec.string, Codec.int, Some(timeToLive))
    }
}
