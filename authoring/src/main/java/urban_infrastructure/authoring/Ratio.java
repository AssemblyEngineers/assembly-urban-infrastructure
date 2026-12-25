package urban_infrastructure.authoring;

import java.math.BigInteger;
import org.assemblyengine.extension.api.Rational;

/// An exact fraction, which places along a structure and heights are worked out in before they are
/// rounded once.
///
/// @param num the numerator
/// @param den the denominator, above 0
record Ratio(BigInteger num, BigInteger den) implements Comparable<Ratio> {
  static final Ratio ZERO = of(0);
  static final Ratio ONE = of(1);
  private static final BigInteger TWO = BigInteger.valueOf(2);

  Ratio {
    if (den.signum() < 0) {
      num = num.negate();
      den = den.negate();
    }
    BigInteger shared = num.gcd(den);
    if (shared.signum() != 0 && !shared.equals(BigInteger.ONE)) {
      num = num.divide(shared);
      den = den.divide(shared);
    }
  }

  static Ratio of(long value) {
    return new Ratio(BigInteger.valueOf(value), BigInteger.ONE);
  }

  static Ratio of(long num, long den) {
    return new Ratio(BigInteger.valueOf(num), BigInteger.valueOf(den));
  }

  static Ratio of(Rational value) {
    return of(value.numerator(), value.denominator());
  }

  Ratio plus(Ratio other) {
    return new Ratio(num.multiply(other.den).add(other.num.multiply(den)), den.multiply(other.den));
  }

  Ratio minus(Ratio other) {
    return plus(new Ratio(other.num.negate(), other.den));
  }

  Ratio times(Ratio other) {
    return new Ratio(num.multiply(other.num), den.multiply(other.den));
  }

  Ratio times(long other) {
    return times(of(other));
  }

  Ratio over(long other) {
    return new Ratio(num, den.multiply(BigInteger.valueOf(other)));
  }

  /// @param other not zero
  Ratio over(Ratio other) {
    return new Ratio(num.multiply(other.den), den.multiply(other.num));
  }

  @Override
  public int compareTo(Ratio other) {
    return num.multiply(other.den).compareTo(other.num.multiply(den));
  }

  /// The greatest whole number that is not above this.
  long floor() {
    BigInteger[] division = num.divideAndRemainder(den);
    BigInteger floor =
        division[1].signum() < 0 ? division[0].subtract(BigInteger.ONE) : division[0];
    return floor.longValueExact();
  }

  /// The nearest whole number, a half going up.
  long halfUp() {
    return new Ratio(num.multiply(TWO).add(den), den.multiply(TWO)).floor();
  }

  /// The nearest whole number, a half going down.
  long halfDown() {
    return -new Ratio(num.negate(), den).halfUp();
  }

  /// The nearest whole number, a half going toward a place: down when this is above it, up when it
  /// is below, and at the place itself to the side asked for.
  long halfToward(Ratio place, boolean upAtThePlace) {
    int side = compareTo(place);
    if (side == 0) {
      return upAtThePlace ? halfUp() : halfDown();
    }
    return side > 0 ? halfDown() : halfUp();
  }
}
