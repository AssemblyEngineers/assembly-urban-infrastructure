package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.TreeMap;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedSupport;

/// The supports of any bridge type as a caller asks about them, over a deck of 5 that it carries on
/// a line that is straight, curved, climbing and both.
final class TypeSupportsTest {
  /// The ground: flat and far enough under every deck.
  private static final long FLOOR = 44;

  private static final Map<String, Element> TYPES =
      TypeText.read(
          TypeSources.library()
              + """

              bridge_type one_end {
                abutments = start
                supports = [{ part = pier every = 9 }]
              }

              bridge_type paired {
                abutments = none
                max_span = 24
                supports = [
                  { part = pier every = 9 footing = footing },
                  { part = bearing at = 1/2 }
                ]
              }
              """);

  private static final List<String> NAMES = List.of("std_piers", "std_bents", "std_arch", "paired");

  private static final Map<String, StructureLine> LINES =
      Map.of(
          "straight",
          line(List.of(0L, 0L), at(0, 64, 0), at(48, 64, 0)),
          "curved",
          line(List.of(0L, 16L, 0L), at(0, 64, 0), at(30, 64, 0), at(30, 64, 30)),
          "climbing",
          line(List.of(0L, 0L), at(0, 64, 0), at(48, 70, 0)),
          "curved climbing",
          line(List.of(0L, 16L, 0L), at(0, 64, 0), at(30, 68, 0), at(30, 72, 30)));

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  private static StructureLine line(List<Long> radii, Position... corners) {
    return TypeSite.line(List.of(corners), radii);
  }

  private static StructureType type(String name) {
    return StructureType.read(TypeSite.problem(TYPES), new Name(name), StructureType.Kind.BRIDGE);
  }

  private static TypeRequest request(StructureLine line, Ground ground) {
    return new TypeRequest(
        line, TypeSite.engine(), TypeSite.kit(), ground, TypeSite.ROLES, TypeDeck.carried(5, 1));
  }

  private static Supports.Question question(TypeSupports asked, StructureLine line) {
    return new Supports.Question(
        Supports.walked(line, TypeSite.engine(), TypeSite.ROLES),
        line.first(),
        line.last(),
        asked.rows(),
        new Supports.Deck(new Supports.Across(-2, 2), _ -> line.stations().getFirst().y()),
        asked.maxSpan(),
        OptionalLong.empty(),
        asked.startAbutment(),
        asked.endAbutment(),
        asked.lowest(),
        asked.highest(),
        4,
        6,
        false,
        List.of(),
        new KeepOut(new Name("arch"), List.of(), List.of()),
        SupportTerrain.flat(FLOOR));
  }

  /// What a road does with a type it does not know: ask where its supports can stand, then lay the
  /// type over the answer.
  @Test
  void asksSupportsAboutAnyTypeAndLaysItOverTheAnswer() {
    LINES.forEach((shape, line) -> {
      for (String name : NAMES) {
        TypeSupports asked = TypeSupports.of(type(name), request(line, Ground.level(FLOOR)));
        Supports.Question question = question(asked, line);

        var placed =
            assertInstanceOf(
                Supports.Answer.Placed.class, Supports.place(question), name + " " + shape);
        TypeLayout layout =
            TypeLayout.lay(type(name), request(line, Supports.ground(question, placed)));

        assertStandsWherePlaced(placed, layout, name + " " + shape);
      }
    });
  }

  /// Each support of the answer that stands is laid, over the station the answer gives it. A row of
  /// two legs lays two supports there.
  private static void assertStandsWherePlaced(
      Supports.Answer.Placed placed, TypeLayout layout, String told) {
    var places =
        placed.places().stream()
            .filter(place -> !place.leftOut())
            .sorted(
                Comparator.comparingInt(Supports.Place::row)
                    .thenComparingInt(Supports.Place::station))
            .toList();
    var laid = new TreeMap<List<Integer>, Integer>(Comparator.comparing(List::toString));
    layout.line().supports().stream()
        .filter(support -> support.outcome() != SolvedSupport.SKIPPED)
        .forEach(support ->
            laid.put(List.of(support.entry(), support.firstStation()), support.lastStation()));
    var spans =
        laid.entrySet().stream()
            .sorted(
                Comparator.<Map.Entry<List<Integer>, Integer>>comparingInt(
                        entry -> entry.getKey().get(0))
                    .thenComparingInt(entry -> entry.getKey().get(1)))
            .toList();

    assertEquals(places.size(), spans.size(), told);
    for (int i = 0; i < places.size(); i++) {
      var span = spans.get(i);
      int station = places.get(i).station();
      assertEquals(places.get(i).row(), span.getKey().get(0), told);
      assertTrue(
          station >= span.getKey().get(1) && station <= span.getValue(),
          told + ": station " + station + " of " + span.getKey().get(1) + " to " + span.getValue());
    }
  }

  /// A carried deck is one block thick, so it is the lowest and the highest block of its columns.
  @Test
  void givesTheColumnsOfTheCarriedDeckAtItsHeights() {
    LINES.forEach((shape, line) -> {
      var surface = new HashMap<Position, Long>();
      for (Position cell :
          CarriedDeck.surface(
              line.stations(), line.line().cells(5), 0, line.stations().size() - 1)) {
        surface.put(at(cell.x(), 0, cell.z()), cell.y());
      }

      TypeSupports asked = TypeSupports.of(type("std_bents"), request(line, Ground.level(FLOOR)));

      surface.forEach((column, height) -> {
        assertEquals(height, asked.lowest().get(column), shape + " " + column);
        assertEquals(height, asked.highest().get(column), shape + " " + column);
      });
      assertTrue(asked.lowest().keySet().containsAll(surface.keySet()), shape);
    });
  }

  @Test
  void givesTheRowsInTheTypesOrderWithItsSpanAndItsAbutments() {
    StructureLine line = LINES.get("straight");

    TypeSupports paired = TypeSupports.of(type("paired"), request(line, Ground.level(FLOOR)));
    TypeSupports piers = TypeSupports.of(type("std_piers"), request(line, Ground.level(FLOOR)));

    assertEquals(2, paired.rows().size());
    assertEquals(9, ((Supports.Every) paired.rows().get(0).spacing()).every());
    assertInstanceOf(Supports.At.class, paired.rows().get(1).spacing());
    assertEquals(OptionalLong.of(24), paired.maxSpan());
    assertEquals(0, paired.startAbutment());
    assertEquals(0, paired.endAbutment());
    assertEquals(OptionalLong.empty(), piers.maxSpan());
    assertEquals(1, piers.startAbutment());
    assertEquals(1, piers.endAbutment());
    TypeSupports oneEnd = TypeSupports.of(type("one_end"), request(line, Ground.level(FLOOR)));
    assertEquals(1, oneEnd.startAbutment());
    assertEquals(0, oneEnd.endAbutment());
  }

  /// Under a type with guides, what hangs from the deck lies lower than the deck.
  @Test
  void givesTheColumnsThatTheTypesOwnSolveReads() {
    TypeRequest request = request(LINES.get("straight"), Ground.level(FLOOR));

    TypeSupports asked = TypeSupports.of(type("std_arch"), request);

    SupportRows solved = SupportRows.of(type("std_arch"), request);
    assertEquals(solved.lowest(), asked.lowest());
    assertEquals(solved.highest(), asked.highest());
    assertNotEquals(asked.lowest(), asked.highest());
  }

  @Test
  void refusesATypeThatHasNoSupportsToPlaceAndADeckThatIsNone() {
    StructureType wall =
        StructureType.read(
            TypeSite.problem(TYPES), new Name("std_retaining"), StructureType.Kind.WALL);
    TypeRequest bare =
        new TypeRequest(
            LINES.get("straight"),
            TypeSite.engine(),
            TypeSite.kit(),
            Ground.level(FLOOR),
            TypeSite.ROLES,
            TypeDeck.none());

    var refused =
        assertThrows(
            IllegalArgumentException.class,
            () -> TypeSupports.of(wall, request(LINES.get("straight"), Ground.level(FLOOR))));
    assertThrows(IllegalArgumentException.class, () -> TypeSupports.of(type("std_piers"), bare));

    assertEquals(
        "only a bridge type has supports that Supports places, and std_retaining is not one",
        refused.getMessage());
  }
}
