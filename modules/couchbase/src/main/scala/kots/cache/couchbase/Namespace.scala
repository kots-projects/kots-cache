package kots.cache.couchbase

/** Id prefix free of the separator and of the `LIKE` wildcards. */
final class Namespace private (val value: String)

object Namespace {

  private val forbidden = Set(':', '%', '_', '\\')

  def parse(raw: String): Either[String, Namespace] =
    if (raw.isEmpty) Left("namespace is empty")
    else if (raw.exists(forbidden)) Left(s"namespace '$raw' has a reserved character")
    else Right(new Namespace(raw))
}
