package kots.cache.couchbase

import cats.effect.IO
import com.couchbase.client.java.Cluster
import com.couchbase.client.java.manager.query.CreatePrimaryQueryIndexOptions
import kots.cache.{Cache, CacheContract, Codec}

final class CouchbaseCacheSuite extends CacheContract {

  private lazy val cluster = Cluster.connect("couchbase://127.0.0.1", "Administrator", "password")

  private lazy val collection = {
    val bucket = cluster.bucket("cache")
    bucket.waitUntilReady(java.time.Duration.ofSeconds(60))
    cluster
      .queryIndexes()
      .createPrimaryIndex(
        "cache",
        CreatePrimaryQueryIndexOptions.createPrimaryQueryIndexOptions().ignoreIfExists(true),
      )
    bucket.defaultCollection()
  }

  override def afterAll(): Unit = {
    cluster.disconnect()
    super.afterAll()
  }

  private def cacheIn(name: String): Cache[IO, String, Int] =
    CouchbaseCache.of[IO, String, Int](
      cluster,
      collection,
      bucketName = "cache",
      keyCodec = Codec.string,
      valueCodec = Codec.int,
      namespace = Namespace.parse(name).toOption.get,
      timeToLive = None,
    )

  test("a clear of one namespace leaves another that shares its prefix") {
    val run = java.util.UUID.randomUUID().toString
    val app = cacheIn(s"app-$run")
    val apps = cacheIn(s"app-${run}s")
    for {
      _ <- app.put("k", 1)
      _ <- apps.put("k", 2)
      _ <- app.clear
      cleared <- app.get("k")
      kept <- apps.get("k")
      _ <- apps.clear
    } yield assertEquals((cleared, kept), (None, Some(2)))
  }

  def cache: IO[Cache[IO, String, Int]] =
    IO(cacheIn(s"contract-${java.util.UUID.randomUUID()}"))
}
