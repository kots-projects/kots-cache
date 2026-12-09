package kots.cache.redis

import cats.effect.IO
import cats.syntax.all._
import dev.profunktor.redis4cats.Redis
import dev.profunktor.redis4cats.RedisCommands
import dev.profunktor.redis4cats.effect.Log.NoOp._
import kots.cache.Codec
import munit.CatsEffectSuite

import java.util.UUID

/** The keys of one namespace, streamed page by page and decoded. */
final class RedisKeysSuite extends CatsEffectSuite {

  private lazy val allocated: (RedisCommands[IO, String, String], IO[Unit]) =
    Redis[IO].utf8("redis://127.0.0.1").allocated.unsafeRunSync()(munitIORuntime)

  override def afterAll(): Unit = {
    allocated._2.unsafeRunSync()(munitIORuntime)
    super.afterAll()
  }

  private def storeIn(ns: String): RedisStore[IO, Int, Int] =
    RedisCache.store[IO, Int, Int](allocated._1, Codec.int, Codec.int, Names.of(ns), timeToLive = None)

  test("the keys of a namespace stream across several pages, decoded, and only its own") {
    val run = UUID.randomUUID()
    val mine = storeIn(s"keys-$run")
    val other = storeIn(s"keys-$run-other")
    for {
      _ <- (0 until 250).toList.traverse_(n => mine.put(n, n))
      _ <- other.put(9999, 1)
      seen <- mine.keys.compile.toList
      theirs <- other.keys.compile.toList
      _ <- mine.clear *> other.clear
    } yield {
      assertEquals(seen.sorted, (0 until 250).toList)
      assertEquals(theirs, List(9999))
    }
  }

  test("a key that does not decode fails the stream with the codec error") {
    val ns = s"keys-${UUID.randomUUID()}"
    val store = storeIn(ns)
    (allocated._1.set(s"$ns:not-a-number", "1") *> store.keys.compile.toList.attempt <* allocated._1.del(s"$ns:not-a-number")).map {
      case Left(CodecException(_)) => ()
      case other                   => fail(other.toString)
    }
  }

  test("a store is a cache like the one of builds") {
    val store = storeIn(s"keys-${UUID.randomUUID()}")
    (store.put(1, 2) *> store.get(1) <* store.clear).assertEquals(Some(2))
  }
}
