package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.Name;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;

/// The exact values of a guide's points under each join, and at the limits of what a type writes.
final class GuideCurveTest {
  private static final List<Ratio> QUARTERS =
      List.of(Ratio.ZERO, Ratio.of(1, 4), Ratio.of(3, 4), Ratio.ONE);

  private static GuideCurve curve(TypeSpec.Join join, long... values) {
    return new GuideCurve(QUARTERS, Arrays.stream(values).mapToObj(Ratio::of).toList(), join);
  }

  private static Ratio at(GuideCurve curve, long num, long den) {
    return curve.at(Ratio.of(num, den));
  }

  @Test
  void straightJoinsEachPairOfPointsByALine() {
    GuideCurve curve = curve(TypeSpec.Join.STRAIGHT, 0, 4, 1, 1);

    assertEquals(Ratio.of(2), at(curve, 1, 8));
    assertEquals(Ratio.of(4), at(curve, 1, 4));
    assertEquals(Ratio.of(5, 2), at(curve, 1, 2));
    assertEquals(Ratio.of(1), at(curve, 7, 8));
  }

  @Test
  void stepsHoldAPointUpToTheNextWhichTakesItsOwnShare() {
    GuideCurve curve = curve(TypeSpec.Join.STEPS, 2, 6, 1, 3);

    assertEquals(Ratio.of(2), at(curve, 249, 1000));
    assertEquals(Ratio.of(6), at(curve, 1, 4));
    assertEquals(Ratio.of(6), at(curve, 749, 1000));
    assertEquals(Ratio.of(1), at(curve, 3, 4));
    assertEquals(Ratio.of(3), at(curve, 1, 1));
  }

  @Test
  void smoothIsAHermiteCubicWhoseSlopesComeFromTheNeighbors() {
    var curve =
        new GuideCurve(
            List.of(Ratio.ZERO, Ratio.of(1, 2), Ratio.ONE),
            List.of(Ratio.ZERO, Ratio.of(8), Ratio.ZERO),
            TypeSpec.Join.SMOOTH);

    // The slopes are 16, 0 and -16, so the first half is 8(s + s^2 - s^3) with s = 2t.
    assertEquals(Ratio.of(71, 64), at(curve, 1, 16));
    assertEquals(Ratio.of(19, 8), at(curve, 1, 8));
    assertEquals(Ratio.of(5), at(curve, 1, 4));
    assertEquals(Ratio.of(57, 8), at(curve, 3, 8));
    assertEquals(Ratio.of(8), at(curve, 1, 2));
    assertEquals(Ratio.of(57, 8), at(curve, 5, 8));
  }

  @Test
  void aSmoothCurveOfTwoPointsIsStraight() {
    var curve =
        new GuideCurve(
            List.of(Ratio.of(1, 4), Ratio.of(3, 4)),
            List.of(Ratio.of(2), Ratio.of(9)),
            TypeSpec.Join.SMOOTH);

    assertEquals(Ratio.of(11, 2), at(curve, 1, 2));
    assertEquals(Ratio.of(15, 4), at(curve, 3, 8));
  }

  @Test
  void theFirstAndTheLastPointHoldBeyondThem() {
    for (TypeSpec.Join join : TypeSpec.Join.values()) {
      var curve =
          new GuideCurve(
              List.of(Ratio.of(1, 4), Ratio.of(3, 4)), List.of(Ratio.of(2), Ratio.of(9)), join);

      assertEquals(Ratio.of(2), at(curve, 0, 1), join.name());
      assertEquals(Ratio.of(2), at(curve, 1, 8), join.name());
      assertEquals(Ratio.of(9), at(curve, 7, 8), join.name());
      assertEquals(Ratio.of(9), at(curve, 1, 1), join.name());
    }
  }

  @Test
  void theBoundsOfASmoothCurveHoldItsOvershoot() {
    var curve =
        new GuideCurve(
            QUARTERS,
            List.of(Ratio.ZERO, Ratio.of(8), Ratio.of(8), Ratio.ZERO),
            TypeSpec.Join.SMOOTH);

    Ratio highest = curve.highest();
    Ratio middle = at(curve, 1, 2);

    assertTrue(middle.compareTo(Ratio.of(8)) > 0, "it rises past its points");
    assertTrue(highest.compareTo(middle) >= 0, highest.toString());
    assertTrue(curve.lowest().compareTo(Ratio.ZERO) <= 0);
  }

  /// 64 points with the largest numbers a type can write, in pairs a part in 10^18 apart, on the
  /// longest line. A smooth curve has its steepest slopes there. Every value stays within a third
  /// of the spread of the points' values, so that each rounds to a `long`.
  @Test
  void sixtyFourPointsAtTheLimitsAreWorkedOutExactly() {
    long length = Solved.MAX_STATIONS - 1;
    long parts = 1_000_000_000_000_000_000L;
    var points = new ArrayList<TypeSpec.Point>();
    for (int i = 0; i < 64; i++) {
      Ratio place = Ratio.of(i / 2 * (parts / 32) + i % 2, parts);
      int sign = i % 4 < 2 ? 1 : -1;
      points.add(new TypeSpec.Point(place, 384L * sign, Ratio.of(4L * sign), 64L * sign));
    }
    // The guide's own up and share are the largest too, and the points swing about them.
    long middle = 384 + 4 * length;
    long swing = 384 + 4 * length;

    for (TypeSpec.Join join : TypeSpec.Join.values()) {
      TypeSpec.Guide guide = guide(points, join);
      GuideCurve height = GuideCurve.height(guide, length);
      GuideCurve across = GuideCurve.across(guide);
      long over = join == TypeSpec.Join.SMOOTH ? 2 * swing / 3 + 1 : 0;

      assertTrue(height.highest().compareTo(Ratio.of(middle + swing)) >= 0, join.name());
      assertTrue(height.highest().compareTo(Ratio.of(middle + swing + over)) <= 0, join.name());
      assertTrue(height.lowest().compareTo(Ratio.of(middle - swing - over)) >= 0, join.name());
      for (long k = 0; k <= length; k += 4099) {
        Ratio t = Ratio.of(k, length);
        assertTrue(height.at(t).compareTo(height.highest()) <= 0, join + " " + k);
        assertTrue(height.at(t).compareTo(height.lowest()) >= 0, join + " " + k);
        assertTrue(Math.abs(across.at(t).halfUp()) <= 107, join + " " + k);
      }
      // Each point, and the middle of a pair of points.
      for (int i = 0; i < points.size(); i += 2) {
        Ratio place = points.get(i).at();
        assertEquals(height.values().get(i), height.at(place), join + " " + i);
        Ratio between = place.plus(points.get(i + 1).at()).over(Ratio.of(2));
        assertTrue(height.at(between).compareTo(height.highest()) <= 0, join + " " + i);
      }
    }
  }

  private static TypeSpec.Guide guide(List<TypeSpec.Point> points, TypeSpec.Join join) {
    return new TypeSpec.Guide(
        new Name("g"),
        TypeSpec.Aside.BOTH,
        64,
        TypeSpec.Base.FIRST,
        false,
        Ratio.ZERO,
        Ratio.ONE,
        384,
        OptionalLong.empty(),
        384,
        Ratio.of(4),
        null,
        Ratio.of(4),
        Optional.empty(),
        33,
        64,
        points,
        join);
  }
}
