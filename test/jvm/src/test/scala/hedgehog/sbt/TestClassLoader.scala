package hedgehog.sbt

object TestClassLoader {

  /** The class loader that loads the fixtures of `FrameworkTest`. */
  def get: ClassLoader =
    getClass.getClassLoader
}
