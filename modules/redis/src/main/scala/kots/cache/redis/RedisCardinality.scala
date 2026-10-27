package kots.cache.redis

import cats.MonadThrow
import cats.data.NonEmptyList
import cats.syntax.all._
import dev.profunktor.redis4cats.RedisCommands
import dev.profunktor.redis4cats.effects.ScriptOutputType
import kots.cache.{Cardinality, Encoder}

import scala.concurrent.duration.FiniteDuration

object RedisCardinality {

  private val Batch = 1000

  private val addScript: String =
    """redis.call('PFADD', KEYS[1], unpack(ARGV, 2))
      |redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[1]))
      |return 1""".stripMargin

  /** HyperLogLog counter (about 0.81% standard error) under a namespace. */
  def of[F[_]: MonadThrow, K, M](
    commands: RedisCommands[F, String, String],
    keyEncoder: Encoder[K],
    memberEncoder: Encoder[M],
    namespace: Namespace,
    timeToLive: FiniteDuration,
  ): Cardinality[F, K, M] =
    new Cardinality[F, K, M] {
      private def raw(key: K): String = s"${namespace.value}:${keyEncoder.encode(key)}"

      def add(key: K, members: NonEmptyList[M]): F[Unit] =
        members.toList.map(memberEncoder.encode).grouped(Batch).toList.traverse_ { batch =>
          commands.eval(addScript, ScriptOutputType.Integer, List(raw(key)), timeToLive.toMillis.toString :: batch)
        }

      def estimate(key: K): F[Long] = commands.pfCount(raw(key))
    }
}
