package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.TestStructure.ARCH;
import static urban_infrastructure.authoring.TestStructure.ROAD;
import static urban_infrastructure.authoring.TestStructure.assertStop;
import static urban_infrastructure.authoring.TestStructure.subject;

import earthworks.authoring.Formation;
import earthworks.authoring.Refusal;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The public reader of a host, on a road that is straight, curved, climbing and both.
final class HostTest {
  private static final Map<String, Object> STRAIGHT =
      road(List.of(at(0, 70, 0), at(20, 70, 0)), List.of(), 3);

  private static final Map<String, Object> CURVED =
      road(List.of(at(0, 70, 4), at(0, 70, 0), at(4, 70, 0), at(16, 70, 0)), List.of(2L, 0L), 3);

  /// Up two blocks in twelve stations.
  private static final Map<String, Object> CLIMBING =
      road(List.of(at(0, 70, 0), at(12, 72, 0)), List.of(), 3);

  /// North, round a corner of radius 2, east to (4, 0), then up two blocks to (16, 0).
  private static final Map<String, Object> CURVED_CLIMBING =
      road(List.of(at(0, 70, 4), at(0, 70, 0), at(4, 70, 0), at(16, 72, 0)), List.of(2L, 0L), 3);

  private static final List<Map<String, Object>> ROADS =
      List.of(STRAIGHT, CURVED, CLIMBING, CURVED_CLIMBING);

  private static final BlockState STONE = new BlockState("minecraft:stone", Map.of());

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  private static Map<String, Object> road(List<Position> line, List<Long> radius, long width) {
    var members = new HashMap<String, Object>();
    members.put("line", line);
    if (!radius.isEmpty()) {
      members.put("radius", radius);
    }
    members.put("width", width);
    return members;
  }

  private static Problem carrying(Map<String, Object> road) {
    return TestStructure.problem(Map.of("carries", ROAD), road, List.of());
  }

  private static Host read(Map<String, Object> road) {
    Problem problem = carrying(road);
    return Host.read(problem, problem.named(ROAD));
  }

  @Test
  void givesTheStationsOfAStraightAndOfAClimbingRoadAtTheirHeights() {
    var level = new ArrayList<Position>();
    for (int x = 0; x <= 20; x++) {
      level.add(at(x, 70, 0));
    }
    // Two blocks in twelve stations, rounded with halves going up.
    List<Long> climbed = List.of(70L, 70L, 70L, 71L, 71L, 71L, 71L, 71L, 71L, 72L, 72L, 72L, 72L);

    assertEquals(level, read(STRAIGHT).line().stations());
    assertEquals(climbed, read(CLIMBING).line().stations().stream().map(Position::y).toList());
  }

  @Test
  void givesTheStationsOfACurveThatClimbs() {
    List<Position> stations = read(CURVED_CLIMBING).line().stations();

    assertEquals(21, stations.size());
    assertEquals(at(1, 70, 1), stations.get(4));
    assertEquals(at(7, 71, 0), stations.get(11));
    assertEquals(at(16, 72, 0), stations.get(20));
  }

  /// The line is the host's whole one, and what a structure that carries it reads.
  @Test
  void readsTheLineThatAStructureCarryingTheRoadReads() {
    for (Map<String, Object> road : ROADS) {
      Host host = read(road);
      StructureLine carried = StructureLine.read(carrying(road));

      assertEquals(carried.stations(), host.line().stations(), road.toString());
      assertEquals(carried.corners(), host.line().corners());
      assertEquals(carried.radii(), host.line().radii());
      assertEquals(0, host.line().first());
      assertEquals(host.line().stations().size() - 1, host.line().last());
      assertEquals(new StopSubject(ROAD, new Name("line")), host.line().source());
      assertEquals(3, host.width());
    }
  }

  /// Wide enough at a sharp corner that the even grade would step two blocks between two columns
  /// that share a side.
  @Test
  void placesTheStepsOfAClimbingRoadAsTheStructuresDo() {
    var line = List.of(at(0, 70, 30), at(0, 75, 0), at(30, 80, 0));
    Map<String, Object> wide = road(line, List.of(), 15);
    var even = LaidLine.of(line, List.of(0L, 0L, 0L)).stations();

    Host host = read(wide);

    assertFalse(even.equals(host.line().stations()), "the steps are placed");
    assertEquals(StructureLine.read(carrying(wide)).stations(), host.line().stations());
  }

  @Test
  void givesTheSurfaceOfEachColumnAtTheHeightOfTheNearestStation() {
    for (Map<String, Object> road : ROADS) {
      Host host = read(road);

      var columns = new TreeSet<Position>();
      for (Position cell : host.surface()) {
        long nearest =
            host.line().stations().stream()
                .mapToLong(station -> apart(station, cell))
                .min()
                .orElseThrow();
        assertTrue(
            host.line().stations().stream()
                .anyMatch(station -> apart(station, cell) == nearest && station.y() == cell.y()),
            cell.toString());
        columns.add(at(cell.x(), 0, cell.z()));
      }
      assertEquals(
          host.line().line().cells(3).stream().map(cell -> cell.at()).distinct().count(),
          columns.size());
    }
  }

  private static long apart(Position station, Position cell) {
    long dx = station.x() - cell.x();
    long dz = station.z() - cell.z();
    return dx * dx + dz * dz;
  }

  /// North from a corner that the line does not round, and climbing after it.
  private static final Map<String, Object> CORNER_CLIMB =
      road(List.of(at(0, 70, 0), at(20, 70, 0), at(20, 76, -36)), List.of(), 9);

  @Test
  void givesTheDeckThatAStructureCarriesBesideASharpCornerWithAClimbAfterIt() {
    Problem problem = carrying(CORNER_CLIMB);
    Host host = Host.read(problem, problem.named(ROAD));

    List<Position> deck = host.deck();

    assertEquals(CarriedDeck.cells(problem, StructureLine.read(problem)).whole(), Set.copyOf(deck));
    assertEquals(deck.size(), columns(deck).size(), "one block in a column");
    assertEquals(columns(host.surface()), columns(deck));
    assertTrue(host.surface().size() > deck.size(), "the roadway has both legs' heights");
    for (Position cell : deck) {
      assertEquals(nearestHeight(host, cell), cell.y(), cell.toString());
    }
  }

  private static Set<Position> columns(List<Position> cells) {
    var columns = new TreeSet<Position>();
    for (Position cell : cells) {
      columns.add(at(cell.x(), 0, cell.z()));
    }
    return columns;
  }

  /// The height of the station nearest to a cell in plan, the earlier of two as near.
  private static long nearestHeight(Host host, Position cell) {
    Position nearest = host.line().stations().getFirst();
    for (Position station : host.line().stations()) {
      if (apart(station, cell) < apart(nearest, cell)) {
        nearest = station;
      }
    }
    return nearest.y();
  }

  /// The blocks a host claims are those of its deck, and a formation that also holds the other
  /// heights of the roadway claims none of those.
  @Test
  void claimsNoBlockOfTheRoadwayThatIsNotOfTheDeck() {
    Host bare = read(CORNER_CLIMB);
    var both = new TreeSet<Position>(bare.surface());
    both.addAll(bare.deck());
    var claiming = new HashMap<>(CORNER_CLIMB);
    claiming.put(
        "formation",
        formation(claims -> {
          for (Position cell : columns(List.copyOf(both))) {
            List<Position> here =
                both.stream().filter(at -> at.x() == cell.x() && at.z() == cell.z()).toList();
            claims.hold(x(cell), z(cell), y(here.getFirst()), y(here.getLast()), STONE);
          }
        }));

    Set<Position> claimed = read(claiming).claimed();

    assertEquals(Set.copyOf(bare.deck()), claimed);
  }

  @Test
  void givesTheRoadwayAndTheDeckInOrderOfXThenZThenY() {
    Comparator<Position> order =
        Comparator.comparingLong(Position::x)
            .thenComparingLong(Position::z)
            .thenComparingLong(Position::y);
    for (Map<String, Object> road : List.of(CURVED_CLIMBING, CORNER_CLIMB)) {
      Host host = read(road);

      assertEquals(host.surface().stream().sorted(order).toList(), host.surface());
      assertEquals(host.deck().stream().sorted(order).toList(), host.deck());
    }
  }

  @Test
  void readsTheSolvesOwnTarget() {
    Problem problem = TestStructure.problem(CURVED_CLIMBING);

    Host host = Host.read(problem, problem.element());

    assertEquals(new StopSubject(ARCH, new Name("line")), host.line().source());
    assertEquals(read(CURVED_CLIMBING).surface(), host.surface());
  }

  /// The stop names no member, so that the caller can name its own.
  @Test
  void stopsForAnElementThatIsNoHost() {
    Problem problem = carrying(Map.of("width", 3L));

    var refused = assertThrows(Refusal.class, () -> Host.read(problem, problem.named(ROAD)));

    assertStop(refused, "The element road has no line.", TestStructure.SITE, Optional.empty());
    refused.at(subject("over"));
    assertEquals(Optional.of(subject("over")), refused.stopped().stops().getFirst().subject());
  }

  @Test
  void claimsTheCellsOfTheDeckThatTheFormationHoldsAndNoOther() {
    for (Map<String, Object> road : ROADS) {
      Host bare = read(road);
      List<Position> surface = bare.surface();
      Position held = surface.getFirst();
      Position last = surface.getLast();
      Position given = surface.get(1);
      Position owed = surface.get(2);
      var claiming = new HashMap<>(road);
      claiming.put(
          "formation",
          formation(claims -> {
            // The claim of the first cell runs on under the deck.
            claims.hold(x(held), z(held), y(held) - 1, y(held), STONE);
            claims.hold(x(last), z(last), y(last), y(last), STONE);
            claims.hold(40, 40, 70, 70, STONE);
            claims.giveBack(x(given), z(given), y(given), y(given), STONE);
            claims.owe(x(owed), z(owed), y(owed), y(owed), STONE);
          }));

      Set<Position> claimed = read(claiming).claimed();

      assertEquals(new TreeSet<>(Set.of(held, last)), claimed, road.toString());
      assertEquals(List.copyOf(new TreeSet<>(claimed)), List.copyOf(claimed));
    }
  }

  @Test
  void claimsNothingForAHostThatKeepsNoFormation() {
    assertEquals(Set.of(), read(CURVED_CLIMBING).claimed());
  }

  /// The cells that the shared solve keeps a built-in structure off.
  @Test
  void claimsTheCellsThatTheSharedSolveReadsAsTheHostsOwn() {
    var claiming = new HashMap<>(CURVED_CLIMBING);
    claiming.put(
        "formation",
        formation(claims -> {
          for (Position cell : read(CURVED_CLIMBING).surface()) {
            claims.hold(x(cell), z(cell), y(cell), y(cell), STONE);
          }
        }));
    Problem problem = carrying(claiming);
    Set<Position> deck = CarriedDeck.cells(problem, StructureLine.read(problem)).whole();

    Set<Position> claimed = Host.read(problem, problem.named(ROAD)).claimed();

    assertEquals(HostBlocks.held(problem, deck), claimed);
  }

  private static int x(Position at) {
    return (int) at.x();
  }

  private static int y(Position at) {
    return (int) at.y();
  }

  private static int z(Position at) {
    return (int) at.z();
  }

  private static ByteBuffer formation(Consumer<Formation.Builder> claims) {
    var formation = Formation.builder();
    claims.accept(formation);
    var bytes = new ByteArrayOutputStream();
    try {
      formation.writeTo(bytes);
    } catch (IOException impossible) {
      throw new UncheckedIOException(impossible);
    }
    return ByteBuffer.wrap(bytes.toByteArray());
  }
}
