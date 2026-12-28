package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import earthworks.authoring.NaturalGround;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedSlotPoint;

/// Fixtures on decks that climb round curves, over the Engine's own lowering.
final class FixtureClimbTest {
  /// The height of the rock under the bridges.
  private static final int BED = 20;

  /// The line of the proof case `climbing-curve`, 9 wide and 1 in 6 around a corner of radius 24.
  private static final List<Position> CORNERS =
      List.of(at(8, 101, 56), at(8, 109, 8), at(74, 120, 8));

  private static final List<Long> RADII = List.of(0L, 24L, 0L);

  /// A deck, and the slot places of it that parts are wanted at.
  private record Deck(Map<Position, BlockState> cells, List<FixtureSpots.Spot> spots) {}

  private record Turn(List<Position> corners, List<Long> radii, long width) {}

  private static final List<Turn> TURNS =
      List.of(
          new Turn(CORNERS, RADII, 9),
          new Turn(List.of(at(0, 100, 0), at(40, 106, 0), at(40, 112, 40)), List.of(0L, 0L, 0L), 9),
          new Turn(List.of(at(0, 100, 0), at(36, 94, 0), at(36, 88, -36)), List.of(0L, 3L, 0L), 7),
          new Turn(
              List.of(at(0, 100, 0), at(45, 106, 8), at(45, 112, 48)), List.of(0L, 6L, 0L), 5));

  /// Every part at a parapet stands on the highest block of its column, at a step, in the top block
  /// of the deck inside a turn and over a parapet 2 high alike. The only places without one are
  /// those whose column another station's part has.
  @Test
  void aPartAtTheParapetOfAClimbingCurveStandsOnTheFinishedCells() {
    Kit kit = ShippedKitTest.shipped("plain_stone");
    for (Turn turn : TURNS) {
      Deck deck = deck(turn, kit);
      var tops = new HashMap<Position, Long>();
      deck.cells()
          .keySet()
          .forEach(at -> tops.merge(new Position(at.x(), 0, at.z()), at.y(), Math::max));

      for (String part : List.of("bollard", "lamp_single")) {
        List<FixturePlacement.Place> places = place(deck, kit, part);

        assertTrue(places.stream().filter(place -> place.skip().isEmpty()).count() > 20);
        for (FixturePlacement.Place place : places) {
          Position spot = place.spot().at();
          String named = part + " at " + spot + " of " + turn.corners();
          if (place.skip().isPresent()) {
            assertEquals(FixtureSkip.OVERLAPS_PART, place.skip().get(), named);
            continue;
          }
          long foot = place.cells().keySet().stream().mapToLong(Position::y).min().orElseThrow();
          assertEquals(tops.get(new Position(spot.x(), 0, spot.z())) + 1, foot, named);
        }
      }
    }
  }

  @Test
  void theOffsetOfAHalfWidthStaysOnTheEdgeOfADeckRoundACurve() {
    StructureLine line = EngineSite.line(CORNERS, RADII);
    var flat = CORNERS.stream().map(at -> new Position(at.x(), 101, at.z())).toList();
    var probe = Part.of(TypeSite.ROLES.body(), "probe", new BlockState("test:probe", Map.of()));
    var walk =
        new Walk(
            flat,
            RADII,
            forms -> EngineLowering.lower(EngineSite.BOX, forms),
            probe,
            0,
            line.stations().size() - 1);
    Set<Position> deck = columns(line, 9);

    for (int across : new int[] {-4, 4}) {
      for (int station = 0; station < line.stations().size(); station++) {
        Position cell = walk.cell(across, station);
        var column = new Position(cell.x(), 0, cell.z());
        String named = across + " at station " + station + ": " + column;
        assertTrue(deck.contains(column), named);
        assertTrue(atTheEdge(deck, column), named);
      }
    }
  }

  /// Whether a column of a deck has a neighbor, beside it or across a corner, that is not of it.
  private static boolean atTheEdge(Set<Position> deck, Position column) {
    for (long x = -1; x <= 1; x++) {
      for (long z = -1; z <= 1; z++) {
        if (!deck.contains(new Position(column.x() + x, 0, column.z() + z))) {
          return true;
        }
      }
    }
    return false;
  }

  private static Set<Position> columns(StructureLine line, long width) {
    return line.line().cells(width).stream()
        .map(Path.BandCell::at)
        .map(at -> new Position(at.x(), 0, at.z()))
        .collect(Collectors.toSet());
  }

  /// A bridge of `std_bents` with its deck drawn from the kit and its steps placed.
  private static Deck deck(Turn turn, Kit kit) {
    String source = EngineSite.builtIn("std_bents");
    TypeDeck own = TypeDeck.section(new Name("deck_" + turn.width()));
    var types = TypeText.read(source);
    var type = StructureType.read(TypeSite.problem(types), new Name("std_bents"), BRIDGE);
    Ground ground = Ground.level(BED);
    var request =
        new TypeRequest(
            EngineSite.line(turn.corners(), turn.radii()),
            forms -> EngineLowering.lower(EngineSite.BOX, forms),
            kit,
            ground,
            TypeSite.ROLES,
            own);
    StructureLine stepped = DeckLayout.stepped(type.spec(), request);
    TypeLayout layout = EngineSite.lay(source, BRIDGE, stepped, own, ground, kit);

    var cells = new HashMap<Position, BlockState>();
    EngineSite.lowered(layout.forms()).cells().forEach((at, cell) -> cells.put(at, cell.state()));
    var spots = new ArrayList<FixtureSpots.Spot>();
    for (List<SolvedSlotPoint> side : layout.line().pointLists()) {
      for (SolvedSlotPoint point : side) {
        if (point.station() % 4 == 0) {
          spots.add(
              new FixtureSpots.Spot(
                  point.station(), 0, 0, point.at(), point.facing(), false, false));
        }
      }
    }
    spots.sort(Comparator.comparingInt(FixtureSpots.Spot::station));
    return new Deck(cells, spots);
  }

  private static List<FixturePlacement.Place> place(Deck deck, Kit kit, String part) {
    var site = FixtureSite.path(8);
    site.lamps.put("part", part);
    var problem = site.problem();
    var spots =
        new FixtureSpots(
            List.of(),
            List.of(),
            0,
            List.of(),
            0,
            0,
            deck.spots(),
            deck.cells(),
            Set.of(),
            Set.of(),
            new StopSubject(new Name("lamps"), new Name("slot")));
    var world =
        new FixtureWorld(
            rock(),
            NaturalGround.read(problem),
            deck.cells(),
            Set.of(),
            _ -> List.of(),
            _ -> false,
            new TreeSet<>());
    var limits =
        new FixtureLimits(
            EngineSite.BOX, new KeepOut(new Name("lamps"), List.of(), List.of()), Map.of(), 4);
    return FixturePlacement.place(
        spots, FixtureParts.read(problem, kit, spots), world, limits, Set.of());
  }

  private static SnapshotWorld rock() {
    return (SnapshotWorld)
        Proxy.newProxyInstance(
            SnapshotWorld.class.getClassLoader(),
            new Class<?>[] {SnapshotWorld.class},
            (_, method, arguments) -> {
              String block = (int) arguments[1] <= BED ? "minecraft:stone" : "minecraft:air";
              return method.getName().equals("block") ? block : new BlockState(block, Map.of());
            });
  }
}
