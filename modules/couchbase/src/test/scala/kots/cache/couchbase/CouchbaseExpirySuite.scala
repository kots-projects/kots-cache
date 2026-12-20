package kots.cache.couchbase

import cats.effect.IO
import com.couchbase.client.java.Cluster
import kots.cache.{Cache, Codec, ExpiryContract}

import scala.concurrent.duration._

final class CouchbaseExpirySuite extends ExpiryContract {

  private lazy val cluster = Cluster.connect("couchbase://127.0.0.1", "Administrator", "password")

  private lazy val collection = {
    val bucket = cluster.bucket("cache")
    bucket.waitUntilReady(java.time.Duration.ofSeconds(60))
    bucket.defaultCollection()
  }

  override def afterAll(): Unit = {
    cluster.disconnect()
    super.afterAll()
  }

  def timeToLive: FiniteDuration = 4.seconds

  def expiring: IO[Cache[IO, String, Int]] =
    IO {
      CouchbaseCache.of[IO, String, Int](
        cluster,
        collection,
        bucketName = "cache",
        keyCodec = Codec.string,
        valueCodec = Codec.int,
        namespace = Namespace.parse(s"expiry-${java.util.UUID.randomUUID()}").toOption.get,
        timeToLive = Some(timeToLive),
      )
    }
}
