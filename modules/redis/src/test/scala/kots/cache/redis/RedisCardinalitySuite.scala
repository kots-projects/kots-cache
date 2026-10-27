package kots.cache.redis

import cats.effect.IO
import dev.profunktor.redis4cats.Redis
import dev.profunktor.redis4cats.RedisCommands
import dev.profunktor.redis4cats.effect.Log.NoOp._
import kots.cache.{Cardinality, CardinalityContract, Codec}

import scala.concurrent.duration._

final class RedisCardinalitySuite extends CardinalityContract {

  private lazy val allocated: (RedisCommands[IO, String, String], IO[Unit]) =
    Redis[IO].utf8("redis://127.0.0.1").allocated.unsafeRunSync()(munitIORuntime)

  override def afterAll(): Unit = {
    allocated._2.unsafeRunSync()(munitIORuntime)
    super.afterAll()
  }

  def timeToLive: FiniteDuration = 2.seconds
  def tolerance: Double = 0.02

  def counter: IO[Cardinality[IO, String, Int]] =
    IO {
      RedisCardinality.of[IO, String, Int](
        allocated._1,
        Codec.string,
        Codec.int,
        namespace = Names.of(s"uniques-${java.util.UUID.randomUUID()}"),
        timeToLive = timeToLive,
      )
    }
}
