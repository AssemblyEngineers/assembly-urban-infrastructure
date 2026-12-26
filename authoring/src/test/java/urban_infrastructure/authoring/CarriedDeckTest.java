package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;
import static urban_infrastructure.authoring.StructureType.Kind.TUNNEL;
import static urban_infrastructure.authoring.StructureType.Kind.WALL;
import static urban_infrastructure.authoring.TypeCells.BED;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The columns a structure claims of the deck it carries, held to the rule by a search of every
/// station for every column.
final class CarriedDeckTest {
  /// A level leg along x, then one on a slant.
  private static final StructureLine SLANT =
      TypeSite.line(
          List.of(new Position(0, 64, 0), new Position(8, 64, 0), new Position(30, 64, 13)),
          List.of(0L, 0L, 0L));

  /// A climb along x, then a level curve.
  private static final StructureLine CURVE =
      TypeSite.line(
          List.of(
              new Position(0, 61, 0),
              new Position(18, 64, 0),
              new Position(30, 64, 0),
              new Position(30, 64, 20)),
          List.of(0L, 0L, 8L, 0L));

  /// A climb along z, then level.
  private static final StructureLine CLIMB_ALONG_Z =
      TypeSite.line(
          List.of(new Position(0, 61, 0), new Position(0, 64, 18), new Position(0, 64, 30)),
          List.of(0L, 0L, 0L));

  /// There and back along z, with columns between the two legs that are under neither.
  private static final StructureLine U_ALONG_Z =
      TypeSite.line(
          List.of(
              new Position(0, 64, 0),
              new Position(0, 64, 16),
              new Position(10, 64, 16),
              new Position(10, 64, 0)),
          List.of(0L, 0L, 0L, 0L));

  /// There and back along x, with the same gap.
  private static final StructureLine U_ALONG_X =
      TypeSite.line(
          List.of(
              new Position(0, 64, 0),
              new Position(16, 64, 0),
              new Position(16, 64, 10),
              new Position(0, 64, 10)),
          List.of(0L, 0L, 0L, 0L));

  private static StructureLine stretch(StructureLine line, int first, int last) {
    return new StructureLine(
        line.corners(), line.radii(), line.line(), line.stations(), first, last, line.source());
  }

  private static List<Box> claim(StructureLine line, long width, long deep) {
    return CarriedDeck.boxes(line, line.line().cells(width), deep);
  }

  /// The cells of the boxes, each of which is in one box alone.
  private static Set<Position> cells(List<Box> boxes) {
    var cells = new HashSet<Position>();
    for (Box box : boxes) {
      for (long x = box.min().x(); x <= box.max().x(); x++) {
        for (long y = box.min().y(); y <= box.max().y(); y++) {
          for (long z = box.min().z(); z <= box.max().z(); z++) {
            assertTrue(cells.add(new Position(x, y, z)), "two boxes hold " + x + " " + y + " " + z);
          }
        }
      }
    }
    return cells;
  }

  /// Every column of the band whose nearest station of all, the earlier one of two as near, is one
  /// of the stretch, at that station's height and down to the depth of the deck.
  private static Set<Position> expected(StructureLine line, long width, long deep) {
    var cells = new HashSet<Position>();
    for (var cell : line.line().cells(width)) {
      Position column = cell.at();
      int nearest = 0;
      for (int station = 1; station < line.stations().size(); station++) {
        if (squared(column, line.stations().get(station))
            < squared(column, line.stations().get(nearest))) {
          nearest = station;
        }
      }
      if (nearest >= line.first() && nearest <= line.last()) {
        long surface = line.stations().get(nearest).y();
        for (long y = surface - deep + 1; y <= surface; y++) {
          cells.add(new Position(column.x(), y, column.z()));
        }
      }
    }
    return cells;
  }

  private static long squared(Position from, Position to) {
    long x = from.x() - to.x();
    long z = from.z() - to.z();
    return x * x + z * z;
  }

  private static void assertEveryStretchIsClaimedExactly(StructureLine line, long width) {
    int end = line.stations().size() - 1;
    for (int first = 0; first < end; first++) {
      for (int last : new int[] {first + 1, Math.min(first + 7, end), end}) {
        StructureLine part = stretch(line, first, last);

        Set<Position> claimed = cells(claim(part, width, 1));

        assertEquals(expected(part, width, 1), claimed, first + " to " + last);
      }
    }
  }

  @Test
  void claimsExactlyTheColumnsOfItsStretchOnASlant() {
    assertEveryStretchIsClaimedExactly(SLANT, 5);
  }

  @Test
  void claimsExactlyTheColumnsOfItsStretchOnAClimbAndACurve() {
    assertEveryStretchIsClaimedExactly(CURVE, 5);
  }

  @Test
  void claimsExactlyTheColumnsOfItsStretchOnAClimbAlongZ() {
    assertEveryStretchIsClaimedExactly(CLIMB_ALONG_Z, 5);
  }

  @Test
  void claimsNoColumnBetweenTheLegsOfAUTurn() {
    assertEveryStretchIsClaimedExactly(U_ALONG_Z, 5);
    assertEveryStretchIsClaimedExactly(U_ALONG_X, 5);
  }

  @Test
  void neighboringStretchesShareNoColumnAndLeaveNoneOut() {
    int end = SLANT.stations().size() - 1;

    Set<Position> first = cells(claim(stretch(SLANT, 0, 12), 5, 1));
    Set<Position> rest = cells(claim(stretch(SLANT, 13, end), 5, 1));

    var all = new HashSet<>(first);
    all.addAll(rest);
    assertEquals(expected(SLANT, 5, 1), all);
    assertEquals(all.size(), first.size() + rest.size());
  }

  @Test
  void claimsADeepDeckDownToItsUnderside() {
    StructureLine part = stretch(CURVE, 10, 30);

    assertEquals(expected(part, 3, 3), cells(claim(part, 3, 3)));
  }

  @Test
  void joinsAStraightLevelDeckIntoOneBox() {
    StructureLine alongX = TypeSite.stretch(30, 4, 20);
    StructureLine alongZ =
        stretch(
            TypeSite.line(
                List.of(new Position(0, 64, 0), new Position(0, 64, 30)), List.of(0L, 0L)),
            4,
            20);

    assertEquals(
        List.of(new Box(new Position(4, 64, -2), new Position(20, 64, 2))), claim(alongX, 5, 1));
    assertEquals(
        List.of(new Box(new Position(-2, 64, 4), new Position(2, 64, 20))), claim(alongZ, 5, 1));
  }

  @Test
  void everyKindOfLayoutClaimsTheDeckItCarries() {
    String wall = "part = sill top_height = 4";
    String tunnel = "clear_height = 3 portal_form = flush lining = [ { part = one } ]";
    String bridge =
        "abutment = abutment guides = [ { name = g across = 0 base = soffit part = g } ]";
    TypeDeck deck = TypeDeck.carried(5, 1);
    TypeRequest.Choices none = TypeRequest.Choices.none();
    var box =
        List.of(new Box(new Position(0, TypeCells.LINE, -2), new Position(16, TypeCells.LINE, 2)));

    assertEquals(box, TypeCells.of(BRIDGE, bridge, 16, deck, BED, none).layout.carried());
    assertEquals(box, TypeCells.of(TUNNEL, tunnel, 16, deck, BED, none).layout.carried());
    assertEquals(box, TypeCells.of(WALL, wall, 16, deck, BED, none).layout.carried());
  }

  /// Where a wall under a deck ends is for its kind to ask. One that asks for no top under the line
  /// has its blocks laid in the deck, where the check stops them, and none of them left out.
  @Test
  void aWallEndsUnderTheDeckOnlyAsFarAsItsKindAsks() {
    TypeDeck deck = TypeDeck.carried(3, 1);
    TypeRequest.Choices none = TypeRequest.Choices.none();
    var under =
        new TypeRequest.Choices(
            OptionalLong.empty(),
            Optional.empty(),
            OptionalLong.empty(),
            OptionalLong.of(-3),
            OptionalLong.empty(),
            Optional.empty());
    String wall = "part = sill top_height = 2 returns = 0";

    TypeCells silent = TypeCells.of(WALL, wall, 16, deck, BED, none);
    TypeCells asked = TypeCells.of(WALL, wall, 16, deck, BED, under);

    // Heights count from the line, which the deck is at.
    assertTrue(silent.column(8, 0).endsWith("..2 sill"), silent.column(8, 0));
    assertTrue(asked.column(8, 0).endsWith("..-3 sill"), asked.column(8, 0));
  }

  @Test
  void aLayoutClaimsADeckTwoBlocksThickTwoDeep() {
    String tunnel = "clear_height = 3 portal_form = flush lining = [ { part = one } ]";

    List<Box> claimed =
        TypeCells.of(TUNNEL, tunnel, 16, TypeDeck.carried(5, 2), BED, TypeRequest.Choices.none())
            .layout
            .carried();

    var box = new Box(new Position(0, TypeCells.LINE - 1, -2), new Position(16, TypeCells.LINE, 2));
    assertEquals(List.of(box), claimed);
  }

  @Test
  void aStructureWithNoCarriedDeckClaimsNothing() {
    List<Box> own =
        TypeCells.of(
                BRIDGE,
                "abutment = abutment",
                16,
                TypeDeck.section(new Name("deck_5")),
                BED,
                TypeRequest.Choices.none())
            .layout
            .carried();
    List<Box> wall =
        TypeCells.of(
                WALL,
                "part = sill top_height = 4",
                16,
                TypeDeck.none(),
                BED,
                TypeRequest.Choices.none())
            .layout
            .carried();

    assertTrue(own.isEmpty(), own.toString());
    assertTrue(wall.isEmpty(), wall.toString());
  }
}
