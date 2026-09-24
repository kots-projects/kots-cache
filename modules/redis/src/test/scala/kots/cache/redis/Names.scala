package kots.cache.redis

/** Parses a test namespace, failing the test on a bad one. */
object Names {
  def of(raw: String): Namespace = Namespace.parse(raw).fold(message => throw new AssertionError(message), identity)
}
