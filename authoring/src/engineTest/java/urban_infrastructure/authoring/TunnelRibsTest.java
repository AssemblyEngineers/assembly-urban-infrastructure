package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.TUNNEL;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The rings as the Engine lays them, read back by their blocks.
final class TunnelRibsTest {
  private static final long FLOOR = 100;
  private static final long ROOF = 108;

  @Test
  void bothRingsStayWholeWhenAShortSlantLeavesNoGapBetweenThem() {
    for (var line : List.of(EngineSite.straight(1, 0, 1), EngineSite.straight(2, 0, 1))) {
      // Both spacings put the rings at the two ends. Their corners can touch here.
      assertEquals(List.of(0L, (long) line.last()), Places.even(line.last(), 4, 1));
      assertEquals(Places.even(line.last(), 4, 1), Places.even(line.last(), 6, 1));
      var touching = shortRibs(line, 4);
      var fallback = shortRibs(line, 6);

      assertEquals(4, touching.stream().filter(p -> p.y() == FLOOR + 4).count());
      assertTrue(
          touching.containsAll(List.of(line.stations().getFirst(), line.stations().getLast())));
      assertEquals(touching, fallback);
    }
  }

  /// Read the finished rib blocks, including the walls and both faces of each ring.
  private static Set<Position> shortRibs(StructureLine line, int every) {
    String type =
        """
        tunnel_type t {
          clear_width = 7 clear_height = 7 portal_form = flush
          lining = [{ part = one }, { part = one where = roof }, { part = two where = floor }]
          rib = rib rib_every = %d
        }
        """
            .formatted(every);
    var layout = EngineSite.lay(type, TUNNEL, line, TypeDeck.none(), Ground.level(90));
    var ribs = new HashSet<Position>();
    EngineSite.lowered(layout.forms())
        .cells()
        .forEach((p, cell) -> {
          if (cell.state().block().equals("test:rib")) {
            ribs.add(p);
          }
        });
    return ribs;
  }

  @Test
  void aRingClosesAtEachSlantedMouthAndOnAClimb() {
    for (var line :
        List.of(
            EngineSite.straight(45, 0, 45),
            EngineSite.straight(47, 0, 24),
            EngineSite.straight(55, 8, 22))) {
      String type =
          """
          tunnel_type t {
            clear_width = 7 clear_height = 7 portal_form = headwall portal = two
            lining = [{ part = one }, { part = one where = roof }, { part = two where = floor }]
            rib = rib rib_every = 6
          }
          """;
      var layout = EngineSite.lay(type, TUNNEL, line, TypeDeck.none(), Ground.level(90));
      var cells = EngineSite.lowered(layout.forms()).cells();
      var ribs = new HashSet<Position>();
      cells.forEach((p, cell) -> {
        if (cell.state().block().equals("test:rib")) {
          ribs.add(p);
        }
      });
      var spec =
          StructureType.read(TypeSite.problem(TypeText.read(type)), new Name("t"), TUNNEL)
              .spec()
              .tunnel();
      var walk =
          Walk.of(line, forms -> EngineLowering.lower(EngineSite.BOX, forms), TypeSite.ROLES);
      for (var mouth : layout.mouths()) {
        var face = TunnelPortalCover.of(mouth, spec, line, walk, Set.of(), 7);
        assertTrue(face.cover().stream().noneMatch(ribs::contains));
        assertTrue(face.threshold().stream().noneMatch(ribs::contains));
      }
      int count = 0;
      while (!ribs.isEmpty()) {
        var ring = connected(ribs);
        long walls =
            ring.stream()
                .filter(p ->
                    ring.contains(at(p.x(), p.y() + 1, p.z()))
                        && !ring.contains(at(p.x(), p.y() - 1, p.z())))
                .count();
        assertEquals(2, walls, ring.toString());
        count++;
      }
      assertEquals(Places.even(line.last() - 2, 6, 1).size(), count);
    }
  }

  /// Take one whole ring by its touching blocks, including the steps in its floor and roof.
  private static Set<Position> connected(Set<Position> ribs) {
    var group = new HashSet<Position>();
    var pending = new ArrayDeque<Position>();
    pending.add(ribs.iterator().next());
    while (!pending.isEmpty()) {
      Position p = pending.removeFirst();
      if (!ribs.remove(p)) {
        continue;
      }
      group.add(p);
      for (long x = p.x() - 1; x <= p.x() + 1; x++) {
        for (long z = p.z() - 1; z <= p.z() + 1; z++) {
          for (long y = p.y() - 1; y <= p.y() + 1; y++) {
            pending.add(at(x, y, z));
          }
        }
      }
    }
    return group;
  }

  @Test
  void aRibDoesNotTakeAwayASlotsAnchor() {
    String type =
        """
        tunnel_type t {
          clear_width = 5 clear_height = 7 portal_form = flush
          lining = [{ part = one }] rib = rib rib_every = 9
          guides = [{ name = wall side = both across = 1 up = 4 }]
          slots = [{ name = wall follows = wall across = -1 }]
        }
        """;
    var diagonal =
        EngineSite.lay(
            type, TUNNEL, EngineSite.straight(42, 0, 42), TypeDeck.none(), Ground.level(90));
    var bend =
        EngineSite.lay(type, TUNNEL, EngineSite.turn(13, -1), TypeDeck.none(), Ground.level(90));

    assertEquals(List.of(85, 85), diagonal.line().pointLists().stream().map(List::size).toList());
    assertEquals(List.of(32, 27), bend.line().pointLists().stream().map(List::size).toList());
    for (var layout : List.of(diagonal, bend)) {
      var lowered = EngineSite.lowered(layout.forms());
      var slots = layout.line().sweep().slots();
      for (int i = 0; i < slots.size(); i++) {
        var actual = lowered.slots().get(slots.get(i).name()).points();
        var expected = layout.line().pointLists().get(i);
        assertEquals(expected.size(), actual.size());
        for (int j = 0; j < actual.size(); j++) {
          assertEquals(expected.get(j).at(), actual.get(j).at());
          assertEquals(expected.get(j).facing(), actual.get(j).facing());
        }
      }
    }
  }

  @Test
  void aRibIsOneLineBetweenTheWallsOnSlantsAndBends() {
    for (String method : List.of("bored", "covered")) {
      for (int width = 3; width <= 11; width++) {
        for (int octant = 0; octant < 8; octant++) {
          long x = (octant & 1) == 0 ? 48 : 21;
          long z = (octant & 1) == 0 ? 21 : 48;
          x *= (octant & 2) == 0 ? 1 : -1;
          z *= (octant & 4) == 0 ? 1 : -1;
          check(method, width, EngineSite.straight(x, 0, z));
        }
        for (int radius = 12; radius <= 40; radius++) {
          check(method, width, EngineSite.turn(radius, radius % 2 == 0 ? 1 : -1));
        }
      }
    }
  }

  /// Read each rib of a level tunnel by its connected blocks, independently of the layout.
  private static void check(String method, int width, StructureLine line) {
    String type =
        """
        tunnel_type t {
          method = %s clear_width = %d clear_height = 7
          lining = [{ part = one }] portal_form = flush
        }
        """
            .formatted(method, width);
    var ground = Ground.level(90);
    var plain = EngineSite.lay(type, TUNNEL, line, TypeDeck.none(), ground);
    var ribbed =
        EngineSite.lay(
            type.replace("lining", "rib = rib rib_every = 10 lining"),
            TUNNEL,
            line,
            TypeDeck.none(),
            ground);
    var cells = EngineSite.lowered(ribbed.forms()).cells();
    assertEquals(EngineSite.lowered(plain.forms()).cells().keySet(), cells.keySet());
    assertEquals(plain.clear(), ribbed.clear());

    var floor = new HashSet<Position>();
    var roof = new HashSet<Position>();
    var walls = new HashSet<Position>();
    cells.forEach((at, cell) -> {
      if (cell.state().block().equals("test:rib")) {
        var column = at(at.x(), FLOOR, at.z());
        if (at.y() == FLOOR) {
          floor.add(column);
        } else if (at.y() == ROOF) {
          roof.add(column);
        } else {
          walls.add(at);
        }
      }
    });
    assertEquals(floor, roof);
    var clear = new HashSet<>(ribbed.clear());
    for (long station : Places.even(line.last(), 10, 1)) {
      Position center = line.stations().get((int) station);
      var ring = component(floor, center);
      floor.removeAll(ring);
      checkLine(line, (int) station, ring, clear, walls);
    }
    assertTrue(floor.isEmpty(), floor.toString());
    assertTrue(walls.isEmpty(), walls.toString());
  }

  /// Take all blocks that touch the center by a chain of sides or corners.
  private static Set<Position> component(Set<Position> floor, Position center) {
    assertTrue(floor.contains(center), "missing " + center);
    var ring = new HashSet<>(Set.of(center));
    var pending = new ArrayDeque<>(ring);
    while (!pending.isEmpty()) {
      Position at = pending.removeFirst();
      for (long x = at.x() - 1; x <= at.x() + 1; x++) {
        for (long z = at.z() - 1; z <= at.z() + 1; z++) {
          var next = at(x, FLOOR, z);
          if (floor.contains(next) && ring.add(next)) {
            pending.add(next);
          }
        }
      }
    }
    return ring;
  }

  @Test
  void threeStationsMakeOneBandWithoutHoles() {
    var line = EngineSite.straight(60, 0, 23);
    String type =
        """
        tunnel_type t {
          clear_width = 7 clear_height = 7 portal_form = flush
          lining = [{ part = one }] rib = rib rib_every = 12 rib_long = 3
        }
        """;
    var layout = EngineSite.lay(type, TUNNEL, line, TypeDeck.none(), Ground.level(90));
    var cells = EngineSite.lowered(layout.forms()).cells();
    var floor = new HashSet<Position>();
    cells.forEach((at, cell) -> {
      if (at.y() == FLOOR && cell.state().block().equals("test:rib")) {
        floor.add(at);
      }
    });

    for (long start : Places.even(line.last(), 12, 3)) {
      var band = component(floor, line.stations().get((int) start));
      floor.removeAll(band);
      for (int station = (int) start; station < start + 3; station++) {
        assertTrue(band.contains(line.stations().get(station)));
      }
      for (Position p : band) {
        long left =
            band.stream().filter(q -> q.z() == p.z()).mapToLong(Position::x).min().orElseThrow();
        for (long x = left; x < p.x(); x++) {
          assertTrue(band.contains(at(x, FLOOR, p.z())), "gap at " + x + ", " + p.z());
        }
      }
    }
    assertTrue(floor.isEmpty());
  }

  /// Every row across the local heading has one block. Only the two ends rise up the walls.
  private static void checkLine(
      StructureLine line,
      int station,
      Set<Position> ring,
      Set<Position> clear,
      Set<Position> walls) {
    Position before = line.stations().get(Math.max(0, station - 4));
    Position after = line.stations().get(Math.min(line.last(), station + 4));
    boolean alongX = Math.abs(after.x() - before.x()) >= Math.abs(after.z() - before.z());
    var rows = new TreeSet<Long>();
    for (Position p : ring) {
      assertTrue(rows.add(alongX ? p.z() : p.x()), "double row " + ring);
    }
    assertEquals(rows.last() - rows.first() + 1, rows.size());
    for (Position p : ring) {
      long row = alongX ? p.z() : p.x();
      boolean end = row == rows.first() || row == rows.last();
      assertEquals(
          !end,
          clear.contains(at(p.x(), FLOOR + 1, p.z())),
          "wall " + p + " ring " + ring + " station " + station + " line " + line.corners());
      if (end) {
        for (long y = FLOOR + 1; y < ROOF; y++) {
          assertTrue(walls.remove(at(p.x(), y, p.z())), "missing wall " + p);
        }
      }
    }
  }
}
