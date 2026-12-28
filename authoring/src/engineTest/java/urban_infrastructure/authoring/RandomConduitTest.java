package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.ConduitSite.at;
import static urban_infrastructure.authoring.ConduitSite.size;

import earthworks.authoring.Refusal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Random networks of two and three conduits, held to what a network has to be. The checks read the
/// shapes of the conduits and what each of them claims, and share no code with the rule.
final class RandomConduitTest {
  private static final int NETWORKS = 1500;

  /// The height that every shaft of a test ends at.
  private static final long GROUND = 118;

  private static final List<String> NAMES = List.of("a", "b", "c");

  /// What a conduit of a network claims, and what all of them claim together.
  private record Claims(
      Map<Name, Set<Position>> clear,
      Map<Name, Set<Position>> lined,
      Set<Position> allClear,
      Set<Position> allLined) {}

  private record Drawn(
      List<Position> corners, List<Long> radii, ConduitShape.Size size, boolean drain, int shaft) {
    ConduitShape shape(String name) {
      StructureLine line = EngineSite.line(corners, radii);
      List<Integer> shafts = shaft < 0 ? List.of() : List.of(shaft % line.stations().size());
      return ConduitSite.shape(name, line, size, drain, shafts);
    }
  }

  /// A small size, with walls of one block or two and ribs now and then.
  private static ConduitShape.Size drawSize(Random random) {
    var layers = new ArrayList<>(ConduitSite.LAYERS);
    if (random.nextInt(6) == 0) {
      layers.add(new TypeSpec.Layer(new Name("lining"), TypeSpec.Sides.ALL));
    }
    long ribs = random.nextInt(6) == 0 ? 4 : 0;
    return new ConduitShape.Size(between(random, 1, 3), between(random, 2, 3), layers, ribs, 1);
  }

  private static long between(Random random, long from, long to) {
    return from + random.nextLong(to - from + 1);
  }

  private static Drawn draw(Random random) {
    long y = 100 + between(random, -3, 3);
    long rise = random.nextInt(3) == 0 ? between(random, -3, 3) : 0;
    long x = between(random, -10, 4);
    long z = between(random, -10, 4);
    long run = between(random, 8, 16);
    var corners = new ArrayList<Position>();
    var radii = new ArrayList<Long>(List.of(0L, 0L));
    int kind = random.nextInt(4);
    corners.add(at(x, y, z));
    switch (kind) {
      case 0 -> corners.add(at(x + run, y + rise, z));
      case 1 -> corners.add(at(x, y + rise, z + run));
      case 2 -> corners.add(at(x + run, y + rise, z + between(random, 3, run)));
      default -> {
        corners.add(at(x + run, y, z));
        corners.add(at(x + run, y + rise, z + run));
        radii.add(1, random.nextBoolean() ? 4L : 0L);
      }
    }
    if (random.nextBoolean()) {
      Collections.reverse(corners);
    }
    return new Drawn(
        corners,
        radii,
        drawSize(random),
        random.nextInt(5) == 0,
        random.nextInt(5) == 0 ? random.nextInt(8) : -1);
  }

  private static Claims claims(ConduitNetwork network, List<ConduitShape> shapes) {
    var clear = new HashMap<Name, Set<Position>>();
    var lined = new HashMap<Name, Set<Position>>();
    var allClear = new HashSet<Position>();
    var allLined = new HashSet<Position>();
    for (ConduitShape conduit : shapes) {
      Name name = conduit.name();
      var mine = new HashSet<Position>(network.ownClear(name));
      var around = new HashSet<Position>(network.ownLining(name));
      for (ConduitShape.Shaft shaft : conduit.shafts()) {
        shaft.inside(GROUND).stream()
            .filter(at -> network.clearOwner(at).filter(name::equals).isPresent())
            .forEach(mine::add);
        shaft.around(GROUND).stream()
            .filter(at -> network.liningOwner(at).filter(name::equals).isPresent())
            .forEach(around::add);
      }
      clear.put(name, mine);
      lined.put(name, around);
      allClear.addAll(mine);
      allLined.addAll(around);
    }
    return new Claims(clear, lined, allClear, allLined);
  }

  private static Set<Position> designedClear(ConduitShape conduit) {
    var found = new HashSet<>(conduit.clear());
    conduit.shafts().forEach(shaft -> found.addAll(shaft.inside(GROUND)));
    return found;
  }

  private static Set<Position> designedLining(ConduitShape conduit) {
    var found = new HashSet<>(conduit.lining().keySet());
    conduit.shafts().forEach(shaft -> found.addAll(shaft.around(GROUND)));
    return found;
  }

  /// The names, in their order, of the conduits that pass a test.
  private static List<Name> named(List<ConduitShape> shapes, Predicate<ConduitShape> test) {
    return shapes.stream()
        .filter(test)
        .map(ConduitShape::name)
        .sorted(Comparator.comparing(Name::text))
        .toList();
  }

  /// The lined blocks are those the designs line and those around the blocks that junctions open,
  /// whoever has them.
  private static void lined(String seed, List<ConduitShape> shapes, Claims claims) {
    var expected = new HashSet<Position>();
    var designed = new HashSet<Position>();
    for (ConduitShape conduit : shapes) {
      expected.addAll(designedLining(conduit));
      designed.addAll(designedClear(conduit));
    }
    for (Position at : claims.allClear()) {
      if (!designed.contains(at)) {
        expected.addAll(EngineSite.beside(at));
      }
    }
    expected.removeAll(claims.allClear());
    expected.removeIf(at -> at.y() > GROUND);
    assertEquals(expected, claims.allLined(), seed + ": the lined blocks");
  }

  /// Each lined block of a design is the first name's, but a floor, outside the walls of shafts, is
  /// the first of those that keep the block above clear and line it. Gives how many blocks that
  /// takes from the first name.
  private static int owners(String seed, List<ConduitShape> shapes, Claims claims) {
    int floors = 0;
    for (Position at : claims.allLined()) {
      List<Name> lining = named(shapes, conduit -> designedLining(conduit).contains(at));
      if (lining.isEmpty()) {
        continue;
      }
      var above = at(at.x(), at.y() + 1, at.z());
      boolean shaft =
          shapes.stream()
              .flatMap(conduit -> conduit.shafts().stream())
              .anyMatch(up -> up.around(GROUND).contains(at));
      List<Name> keeping = named(shapes, conduit -> conduit.clear().contains(above));
      if (shapes.stream().noneMatch(conduit -> designedClear(conduit).contains(above))) {
        // A block that a junction opens is kept by the one that has it.
        keeping = named(shapes, conduit -> claims.clear().get(conduit.name()).contains(above));
      }
      var claim = new ArrayList<>(keeping);
      claim.retainAll(named(shapes, conduit -> !shaft && conduit.lining().containsKey(at)));

      Name expected = claim.isEmpty() ? lining.getFirst() : claim.getFirst();
      assertTrue(
          claims.lined().get(expected).contains(at), seed + ": " + at + " is not " + expected);
      if (!expected.equals(lining.getFirst())) {
        floors++;
      }
    }
    return floors;
  }

  /// The lowest block of the unbroken run of a set that holds a block, in its column.
  private static long floor(Set<Position> clear, Position at) {
    long y = at.y();
    while (clear.contains(at(at.x(), y - 1, at.z()))) {
      y--;
    }
    return y;
  }

  private static void check(String seed, List<ConduitShape> shapes, Claims claims) {
    int claimed = 0;
    for (ConduitShape conduit : shapes) {
      claimed += claims.clear().get(conduit.name()).size();
      claimed += claims.lined().get(conduit.name()).size();
    }
    var all = new HashSet<>(claims.allClear());
    all.addAll(claims.allLined());
    assertTrue(claimed == all.size(), seed + ": a block is claimed twice");

    var designed = new HashSet<Position>();
    for (ConduitShape conduit : shapes) {
      Set<Position> clear = designedClear(conduit);
      assertTrue(claims.allClear().containsAll(clear), seed + ": a clear block is closed");
      assertTrue(
          Collections.disjoint(claims.allLined(), clear), seed + ": lining in a clear space");
      for (Position at : designedLining(conduit)) {
        assertTrue(all.contains(at), seed + ": a lining block is missing at " + at);
      }
      designed.addAll(clear);
      designed.addAll(designedLining(conduit));
    }
    for (Position at : claims.allClear()) {
      for (Position next : EngineSite.beside(at)) {
        assertTrue(
            all.contains(next) || next.y() > GROUND,
            seed + ": the clear block " + at + " is open at " + next);
      }
    }
    for (Position at : all) {
      assertTrue(
          designed.contains(at)
              || EngineSite.beside(at).stream().anyMatch(claims.allClear()::contains),
          seed + ": a block of no design at " + at);
    }
    walkable(seed, claims.allClear());
  }

  /// Every step of one block between two clear columns has a third block over its lower side.
  private static void walkable(String seed, Set<Position> clear) {
    for (Position at : clear) {
      long low = floor(clear, at);
      for (Position next : EngineSite.beside(at)) {
        if (next.y() == at.y() && clear.contains(next) && floor(clear, next) == low + 1) {
          assertTrue(
              clear.contains(at(at.x(), low + 2, at.z())),
              seed + ": a step at " + at + " has no headroom");
        }
      }
    }
  }

  private static boolean connected(Set<Position> clear) {
    var seen = new HashSet<Position>();
    var next = new ArrayDeque<Position>();
    Position first = clear.iterator().next();
    seen.add(first);
    next.add(first);
    while (!next.isEmpty()) {
      EngineSite.beside(next.remove()).stream()
          .filter(clear::contains)
          .filter(seen::add)
          .forEach(next::add);
    }
    return seen.size() == clear.size();
  }

  /// Where the clear spaces of two conduits touch at floors no more than a block apart and nowhere
  /// else, they are no crossing, and where they touch only further apart, they are one.
  private static void crossings(String seed, List<ConduitShape> shapes, ConduitNetwork network) {
    for (int i = 0; i < shapes.size(); i++) {
      for (int j = i + 1; j < shapes.size(); j++) {
        ConduitShape one = shapes.get(i);
        ConduitShape other = shapes.get(j);
        int near = 0;
        int far = 0;
        for (Position at : one.clear()) {
          var around = new ArrayList<>(EngineSite.beside(at));
          around.add(at);
          for (Position next : around) {
            if (other.clear().contains(next)) {
              long step = floor(one.clear(), at) - floor(other.clear(), next);
              if (Math.abs(step) <= 1) {
                near++;
              } else {
                far++;
              }
            }
          }
        }
        Set<Name> pair = Set.of(one.name(), other.name());
        boolean reported =
            network.clashes().stream()
                .anyMatch(clash ->
                    clash.fault() == ConduitNetwork.Fault.CROSSING
                        && pair.contains(clash.one())
                        && pair.contains(clash.other()));
        assertTrue(far == 0 || near > 0 || reported, seed + ": a crossing is not reported");
        assertTrue(far > 0 || !reported, seed + ": a crossing is reported where none is");
      }
    }
  }

  private static Set<String> told(ConduitNetwork network) {
    return network.clashes().stream()
        .map(clash -> clash.fault() + " " + clash.at())
        .collect(Collectors.toSet());
  }

  @Test
  void everyNetworkIsWholeAndTheSameFromEverySide() {
    var tally = new TreeMap<String, Integer>();
    int checked = 0;
    for (long seed = 0; checked < NETWORKS; seed++) {
      var random = new Random(seed);
      var drawn = new ArrayList<Drawn>();
      int count = 2 + random.nextInt(2);
      var shapes = new ArrayList<ConduitShape>();
      try {
        for (int i = 0; i < count; i++) {
          drawn.add(draw(random));
          shapes.add(drawn.get(i).shape(NAMES.get(i)));
        }
      } catch (Refusal | LaidLine.Unlayable unlayable) {
        tally.merge("not laid", 1, Integer::sum);
        continue;
      }
      checked++;
      String case_ = "seed " + seed;
      for (ConduitShape conduit : shapes) {
        assertTrue(connected(conduit.clear()), case_ + ": a passage is not whole");
      }

      var network = ConduitNetwork.of(shapes);
      Claims claims = claims(network, shapes);
      crossings(case_, shapes, network);
      check(case_, shapes, claims);
      lined(case_, shapes, claims);
      if (owners(case_, shapes, claims) > 0) {
        tally.merge("a floor not of the first name", 1, Integer::sum);
      }
      var turned = new ArrayList<>(shapes);
      Collections.reverse(turned);
      Claims other = claims(ConduitNetwork.of(turned), turned);
      assertTrue(other.equals(claims), case_ + ": the order changes who claims what");

      var renamed = new ArrayList<ConduitShape>();
      var names = new ArrayList<>(NAMES.subList(0, count));
      Collections.rotate(names, 1);
      for (int i = 0; i < count; i++) {
        renamed.add(drawn.get(i).shape(names.get(i)));
      }
      var again = ConduitNetwork.of(renamed);
      Claims byOtherNames = claims(again, renamed);
      owners(case_ + " renamed", renamed, byOtherNames);
      assertTrue(
          byOtherNames.allClear().equals(claims.allClear())
              && byOtherNames.allLined().equals(claims.allLined()),
          case_ + ": the names change the blocks");
      assertTrue(told(again).equals(told(network)), case_ + ": the names change the clashes");

      if (network.clashes().isEmpty()) {
        tally.merge("solve", 1, Integer::sum);
        if (!network.opened().isEmpty()) {
          tally.merge("solve with blocks opened by a junction", 1, Integer::sum);
        }
      } else {
        network.clashes().stream()
            .map(clash -> clash.fault().name())
            .distinct()
            .forEach(fault -> tally.merge("stop: " + fault, 1, Integer::sum));
      }
    }
    System.out.println("Random conduit networks: " + checked + ", " + tally);
  }
}
