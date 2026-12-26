package urban_infrastructure.authoring.copy;

/// A share of a length, in lowest terms, as a type writes it.
record Fraction(long top, long bottom) {
  static final Fraction NONE = new Fraction(0, 1);

  Fraction {
    if (bottom == 0) {
      throw new IllegalArgumentException("a fraction over zero");
    }
    long common = common(Math.abs(top), Math.abs(bottom));
    long sign = bottom < 0 ? -1 : 1;
    top = sign * top / common;
    bottom = sign * bottom / common;
  }

  private static long common(long a, long b) {
    return b == 0 ? Math.max(1, a) : common(b, a % b);
  }

  boolean isZero() {
    return top == 0;
  }

  /// The number of stations this share of a length is, at the nearest.
  long of(long length) {
    return Math.floorDiv(2 * top * length + bottom, 2 * bottom);
  }

  String written() {
    return bottom == 1 ? Long.toString(top) : top + "/" + bottom;
  }
}
