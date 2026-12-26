package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// A question as a test builds it: a bridge along a line, with a deck of one block.
final class SupportAsk {
  final StructureLine line;
  final List<Supports.Row> rows = new ArrayList<>();
  final List<Supports.Below> below = new ArrayList<>();
  final List<Box> keep = new ArrayList<>();
  final List<Box> protections = new ArrayList<>();
  final Map<Position, Long> lowest = new HashMap<>();
  final Map<Position, Long> highest = new HashMap<>();
  SupportWorld world;
  OptionalLong maxSpan = OptionalLong.empty();
  OptionalLong span = OptionalLong.empty();
  boolean inWater;
  int startAbutment = 1;
  int endAbutment = 1;

  /// The height of the deck.
  final long deck;

  private final long width;

  SupportAsk(StructureLine line, long deck, long width, SupportWorld world) {
    this.line = line;
    this.deck = deck;
    this.width = width;
    this.world = world;
    Supports.Walked walk = walk();
    for (long across = -(width - 1) / 2; across <= width / 2; across++) {
      for (int k = line.first(); k <= line.last(); k++) {
        for (Position at : walk.stretch(across, k)) {
          lowest.put(new Position(at.x(), 0, at.z()), deck);
          highest.put(new Position(at.x(), 0, at.z()), deck);
        }
      }
    }
  }

  /// A deck 5 wide at height 64 on a level line toward +x.
  static SupportAsk straight(long length, SupportWorld world) {
    return new SupportAsk(TypeSite.straight(length), TypeCells.LINE, 5, world);
  }

  private Supports.Walked walk() {
    return Supports.walked(line, TypeSite.engine(), TypeSite.ROLES);
  }

  /// A bent of two legs 2 wide at the edges of a deck of a width, under a cap 2 deep.
  Supports.Row bent(long width, Supports.Spacing spacing) {
    long left = -(width - 1) / 2;
    long right = width / 2;
    return new Supports.Row(
        List.of(new Supports.Across(left, left + 1), new Supports.Across(right - 1, right)),
        1,
        1,
        2,
        spacing,
        _ -> deck - 3,
        Optional.of(new Supports.Cap(new Supports.Across(left, right), 2, _ -> deck - 1)));
  }

  /// Bents every 12 stations, as `std_bents` has them.
  SupportAsk bents() {
    rows.add(bent(5, new Supports.Every(12, 6)));
    return this;
  }

  /// A pier 2 wide at the center, with no cap.
  Supports.Row pier(Supports.Spacing spacing) {
    return new Supports.Row(
        List.of(new Supports.Across(0, 1)), 1, 1, 2, spacing, _ -> deck - 1, Optional.empty());
  }

  static Supports.At at(long numerator, long denominator) {
    long shared =
        BigInteger.valueOf(numerator).gcd(BigInteger.valueOf(denominator)).longValueExact();
    return new Supports.At(new Rational(numerator / shared, denominator / shared), 4);
  }

  SupportAsk road(List<Position> cells) {
    below.add(new Supports.Below(new Name("road"), Supports.Below.Kind.ROADWAY, cells));
    return this;
  }

  SupportAsk keep(long x0, long x1) {
    keep.add(new Box(new Position(x0, -64, -16), new Position(x1, 100, 16)));
    return this;
  }

  Supports.Question question() {
    return new Supports.Question(
        walk(),
        line.first(),
        line.last(),
        rows,
        new Supports.Deck(new Supports.Across(-(width - 1) / 2, width / 2), _ -> deck),
        maxSpan,
        span,
        startAbutment,
        endAbutment,
        lowest,
        highest,
        4,
        6,
        inWater,
        below,
        new KeepOut(new Name("bridge"), keep, protections),
        world);
  }

  Supports.Answer answer() {
    return Supports.place(question());
  }

  Supports.Answer.Placed placed() {
    Supports.Answer answer = answer();
    if (answer instanceof Supports.Answer.Placed placed) {
      return placed;
    }
    throw new AssertionError(answer);
  }

  Supports.Rejection refused() {
    Supports.Answer answer = answer();
    if (answer instanceof Supports.Answer.Refused refused) {
      assertEquals(1, refused.rejections().size(), refused.toString());
      return refused.rejections().getFirst();
    }
    throw new AssertionError(answer);
  }

  static List<Integer> stations(Supports.Answer.Placed placed) {
    return placed.places().stream()
        .filter(place -> !place.leftOut())
        .map(Supports.Place::station)
        .toList();
  }

  /// The cells of a road's surface over a rectangle at one height.
  static List<Position> surface(long x0, long x1, long y, long z0, long z1) {
    var cells = new ArrayList<Position>();
    for (long x = x0; x <= x1; x++) {
      for (long z = z0; z <= z1; z++) {
        cells.add(new Position(x, y, z));
      }
    }
    return cells;
  }
}
