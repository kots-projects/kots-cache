package kots.cache.couchbase

final class NamespaceSuite extends munit.FunSuite {

  test("a plain name parses") {
    assertEquals(Namespace.parse("app").map(_.value), Right("app"))
  }

  test("a nested namespace is rejected") {
    assert(Namespace.parse("app:tenantB").isLeft)
  }

  test("an empty namespace is rejected") {
    assert(Namespace.parse("").isLeft)
  }

  test("pattern wildcards and the escape are rejected") {
    List("a%", "a_b", "a\\b").foreach(n => assert(Namespace.parse(n).isLeft, n))
  }

  test("the cache takes a parsed namespace, not a string") {
    assert(
      compileErrors(
        """CouchbaseCache.of[cats.effect.IO, String, Int](null, null, "cache", kots.cache.Codec.string, kots.cache.Codec.int, "app", None)""",
      ).nonEmpty,
    )
  }
}
