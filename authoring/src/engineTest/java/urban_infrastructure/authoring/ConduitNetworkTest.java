package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.ConduitSite.at;
import static urban_infrastructure.authoring.ConduitSite.climbed;
import static urban_infrastructure.authoring.ConduitSite.path;
import static urban_infrastructure.authoring.ConduitSite.shafted;
import static urban_infrastructure.authoring.ConduitSite.shape;
import static urban_infrastructure.authoring.ConduitSite.size;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;

/// Each case of the junction rule of `docs/types.md`, built by hand.
final class ConduitNetworkTest {
  private static final ConduitShape.Size SMALL = size(1, 2);

  private static final ConduitShape.Size WIDE = size(3, 3);

  private static ConduitNetwork network(ConduitShape... shapes) {
    return ConduitNetwork.of(List.of(shapes));
  }

  /// The blocks that all of the conduits of a network keep clear.
  private static Set<Position> clear(ConduitNetwork network, ConduitShape... shapes) {
    var clear = new HashSet<Position>();
    for (ConduitShape conduit : shapes) {
      clear.addAll(network.ownClear(conduit.name()));
    }
    return clear;
  }

  /// Whether one can get from one clear block to another through faces.
  private static boolean reaches(Set<Position> clear, Position from, Position to) {
    var seen = new HashSet<Position>();
    var next = new ArrayDeque<Position>();
    next.add(from);
    while (!next.isEmpty()) {
      Position at = next.remove();
      if (at.equals(to)) {
        return true;
      }
      Closing.beside(at).stream().filter(clear::contains).filter(seen::add).forEach(next::add);
    }
    return false;
  }

  private static List<ConduitNetwork.Fault> faults(ConduitNetwork network) {
    return network.clashes().stream().map(ConduitNetwork.Clash::fault).collect(Collectors.toList());
  }

  private static ConduitShape along(String name, long from, long to, long y, long z) {
    return shape(name, path(at(from, y, z), at(to, y, z)), SMALL);
  }

  @Test
  void endsThatShareACapMeet() {
    var one = along("a", 0, 10, 100, 0);
    var other = along("b", 12, 22, 100, 0);
    var network = network(one, other);
    assertEquals(List.of(), faults(network));
    assertEquals(Set.of(at(11, 101, 0), at(11, 102, 0)), network.opened());
    assertTrue(reaches(clear(network, one, other), at(0, 101, 0), at(22, 101, 0)));
  }

  @Test
  void twoCapsKeepTwoEndsApart() {
    var one = along("a", 0, 10, 100, 0);
    var other = along("b", 13, 22, 100, 0);
    var network = network(one, other);
    assertEquals(List.of(), faults(network));
    assertEquals(Set.of(), network.opened());
    assertTrue(!reaches(clear(network, one, other), at(0, 101, 0), at(22, 101, 0)));
  }

  @Test
  void anEndAgainstAWallMeetsAndOneShortDoesNot() {
    var main = shape("main", path(at(10, 100, -10), at(10, 100, 10)), WIDE);
    // The clear space of `main` runs from x 9 to 11, its wall stands at x 8.
    var meets = along("a", 0, 7, 100, 0);
    var short_ = along("a", 0, 6, 100, 0);
    var network = network(main, meets);
    assertEquals(List.of(), faults(network));
    assertEquals(Set.of(at(8, 101, 0), at(8, 102, 0)), network.opened());
    assertTrue(reaches(clear(network, main, meets), at(0, 101, 0), at(10, 101, 0)));

    var apart = network(main, short_);
    assertEquals(Set.of(), apart.opened());
    assertTrue(!reaches(clear(apart, main, short_), at(0, 101, 0), at(10, 101, 0)));
  }

  @Test
  void anEndThatReachesInNeedsNoOpening() {
    var main = shape("main", path(at(10, 100, -10), at(10, 100, 10)), WIDE);
    var one = along("a", 0, 10, 100, 0);
    var network = network(main, one);
    assertEquals(List.of(), faults(network));
    assertTrue(reaches(clear(network, main, one), at(0, 101, 0), at(10, 101, 8)));
    // The wall of the wide conduit is open where the small one comes through.
    assertTrue(network.liningOwner(at(8, 101, 0)).isEmpty());
    assertTrue(network.clearOwner(at(8, 101, 0)).isPresent());
  }

  @Test
  void middlesThatCrossAtOneFloorJoin() {
    var one = along("a", -10, 10, 100, 0);
    var other = shape("b", path(at(0, 100, -10), at(0, 100, 10)), SMALL);
    var network = network(one, other);
    assertEquals(List.of(), faults(network));
    Set<Position> clear = clear(network, one, other);
    assertTrue(reaches(clear, at(-10, 101, 0), at(0, 101, 10)));
    // The shared block is the first name's.
    assertEquals(new Name("a"), network.clearOwner(at(0, 101, 0)).orElseThrow());
  }

  @Test
  void aCrossingNeedsALayer() {
    var under = along("a", -10, 10, 100, 0);
    // The clear space of `under` ends at y 102. A floor at y 104 leaves y 103 solid.
    var over = shape("b", path(at(0, 103, -10), at(0, 103, 10)), SMALL);
    var clean = network(under, over);
    assertEquals(List.of(), faults(clean));
    // The layer is the floor of `b`, so it has it though the name of `under` comes first.
    assertEquals(new Name("b"), clean.liningOwner(at(0, 103, 0)).orElseThrow());

    var tight = shape("b", path(at(0, 102, -10), at(0, 102, 10)), SMALL);
    var clash = network(under, tight);
    assertEquals(List.of(ConduitNetwork.Fault.CROSSING), faults(clash));
    var found = clash.clashes().getFirst();
    assertEquals(101, found.floor());
    assertEquals(103, found.otherFloor());
  }

  @Test
  void aStepOfOneIsOpenedToBeClimbed() {
    var low = along("a", 0, 10, 100, 0);
    var high = shape("b", path(at(10, 101, -10), at(10, 101, 10)), SMALL);
    var network = network(low, high);
    assertEquals(List.of(), faults(network));
    // The column where the two cross is three high, from which one steps up into `b`.
    for (long y = 101; y <= 103; y++) {
      assertTrue(network.clearOwner(at(10, y, 0)).isPresent(), "clear at y " + y);
    }
    assertTrue(reaches(clear(network, low, high), at(0, 101, 0), at(10, 102, 8)));
  }

  @Test
  void anEndUpAStepIsOpenedToBeClimbed() {
    var low = along("a", 0, 8, 100, 0);
    var high = shape("b", path(at(10, 101, -10), at(10, 101, 10)), SMALL);
    var network = network(low, high);
    assertEquals(List.of(), faults(network));
    for (long y = 101; y <= 103; y++) {
      assertTrue(network.clearOwner(at(9, y, 0)).isPresent(), "clear at y " + y);
    }
    assertTrue(network.liningOwner(at(9, 104, 0)).isPresent());
    assertTrue(network.liningOwner(at(9, 100, 0)).isPresent());
  }

  @Test
  void sideBySideJoinsOnlyWhereNothingIsBetween() {
    var one = along("a", 0, 10, 100, 0);
    var touching = along("b", 0, 10, 100, 1);
    var joined = network(one, touching);
    assertEquals(List.of(), faults(joined));
    assertTrue(joined.liningOwner(at(5, 101, 1)).isEmpty());

    var apart = along("b", 0, 10, 100, 2);
    var walled = network(one, apart);
    assertEquals(new Name("a"), walled.liningOwner(at(5, 101, 1)).orElseThrow());
    assertTrue(!reaches(clear(walled, one, apart), at(0, 101, 0), at(0, 101, 2)));
  }

  @Test
  void threeAtOnePlace() {
    var west = along("c", -10, 0, 100, 0);
    var east = along("a", 0, 10, 100, 0);
    var south = shape("b", path(at(0, 100, 0), at(0, 100, 10)), SMALL);
    var network = network(west, east, south);
    assertEquals(List.of(), faults(network));
    Set<Position> clear = clear(network, west, east, south);
    assertTrue(reaches(clear, at(-10, 101, 0), at(10, 101, 0)));
    assertTrue(reaches(clear, at(-10, 101, 0), at(0, 101, 10)));
    assertEquals(new Name("a"), network.clearOwner(at(0, 101, 0)).orElseThrow());
  }

  @Test
  void aBlockThatTwoPairsOpenIsTheFirstNames() {
    var main = shape("main", path(at(10, 100, -10), at(10, 100, 10)), WIDE);
    var network = network(main, along("b", 0, 7, 100, 0), along("a", 0, 7, 100, 0));
    assertEquals(new Name("a"), network.clearOwner(at(8, 101, 0)).orElseThrow());
  }

  @Test
  void aFloorUnderAPassageIsThatConduitsWhateverTheNames() {
    var main = shape("main", path(at(10, 100, -10), at(10, 100, 10)), WIDE);
    // One name comes before `main` and one after it.
    for (String side : List.of("drain", "waste")) {
      var network = network(main, along(side, 0, 10, 100, 0));
      // The walls and the cap of the drain come down to the floor of `main`.
      for (Position at : List.of(at(9, 100, 1), at(10, 100, 1), at(9, 100, -1), at(11, 100, 0))) {
        assertEquals(Optional.of(new Name("main")), network.liningOwner(at), side + " at " + at);
      }
      // Both keep the block above this one clear, so the first of their names has it.
      var first = new Name(side.compareTo("main") < 0 ? side : "main");
      assertEquals(Optional.of(first), network.liningOwner(at(10, 100, 0)), side);
      // Through the wall of `main` the floor is the drain's.
      assertEquals(Optional.of(new Name(side)), network.liningOwner(at(8, 100, 0)), side);
    }
  }

  @Test
  void aFloorUnderAPassageOfTwoIsTheFirstOfTheTwo() {
    var one = shape("b", path(at(10, 100, -10), at(10, 100, 10)), WIDE);
    var other = shape("c", path(at(10, 100, -10), at(10, 100, 10)), WIDE);
    var network = network(one, other, along("a", 0, 10, 100, 0));
    assertEquals(Optional.of(new Name("b")), network.liningOwner(at(10, 100, 1)));
    // A block under no clear one goes by the names, as the corner under the wall of the drain.
    assertEquals(Optional.of(new Name("a")), network.liningOwner(at(5, 100, 1)));
  }

  @Test
  void theClaimOfAFloorDoesNotReachForAnEnd() {
    var one = along("a", 0, 10, 100, 0);
    // The floor of `b` passes through the top of the cap at the far end of `a`.
    var network = network(one, shape("b", path(at(11, 102, -10), at(11, 102, 10)), SMALL));
    var cap = at(11, 102, 0);
    assertEquals(Optional.of(new Name("b")), network.liningOwner(cap));
    assertFalse(network.anothersByName(cap, new Name("a")));
    assertTrue(network.anothersByName(cap, new Name("b")));
  }

  @Test
  void aDrainRunsDownIntoAnother() {
    var main = shape("main", path(at(10, 100, -10), at(10, 100, 10)), WIDE);
    var above = shape("a", path(at(0, 101, 0), at(10, 101, 0)), SMALL, true, List.of());
    assertEquals(List.of(), faults(network(main, above)));
    var below = shape("a", path(at(0, 99, 0), at(10, 99, 0)), SMALL, true, List.of());
    var clash = network(main, below);
    assertEquals(List.of(ConduitNetwork.Fault.DRAIN), faults(clash));
    assertEquals(new Name("a"), clash.clashes().getFirst().one());
  }

  @Test
  void aShaftMayNotRunIntoAConduitAbove() {
    var under = shape("a", path(at(-10, 100, 0), at(10, 100, 0)), SMALL, false, List.of(10));
    var over = shape("b", path(at(0, 108, -10), at(0, 108, 10)), SMALL);
    assertEquals(List.of(ConduitNetwork.Fault.SHAFT), faults(network(under, over)));
    var beside = shape("b", path(at(2, 108, -10), at(2, 108, 10)), SMALL);
    assertEquals(List.of(), faults(network(under, beside)));
    var level = shape("b", path(at(0, 100, -10), at(0, 100, 10)), WIDE);
    assertEquals(List.of(), faults(network(under, level)));
  }

  @Test
  void aShaftIsOpenSkyFromTheSecondBlockOverItsFloor() {
    var under = shafted("a", path(at(-10, 100, 0), at(10, 100, 0)), SMALL, 3, List.of(10));
    var two = shape("b", path(at(-10, 102, 2), at(10, 102, 2)), SMALL);
    assertEquals(List.of(ConduitNetwork.Fault.SHAFT), faults(network(under, two)));
    var one = shape("b", path(at(-10, 101, 2), at(10, 101, 2)), SMALL);
    assertEquals(List.of(), faults(network(under, one)));
  }

  private static ConduitShape.Shaft shaft(ConduitNetwork network, String name) {
    return network.shafts(new Name(name)).getFirst();
  }

  @Test
  void aLadderHangsOnTheRightWallOfTheWayItRuns() {
    var ways =
        Map.of(
            Side.EAST, List.of(at(0, 100, 0), at(10, 100, 0), at(0, 0, 1)),
            Side.SOUTH, List.of(at(0, 100, 0), at(0, 100, 10), at(-1, 0, 0)),
            Side.WEST, List.of(at(10, 100, 0), at(0, 100, 0), at(0, 0, -1)),
            Side.NORTH, List.of(at(0, 100, 10), at(0, 100, 0), at(1, 0, 0)));
    ways.forEach((way, ends) -> {
      var main = climbed("a", path(ends.get(0), ends.get(1)), SMALL, 1, List.of(5));
      var up = shaft(network(main), "a");
      assertEquals(way, up.facing());
      Position rung = up.rung(up.floor());
      var behind = at(rung.x() + ends.get(2).x(), rung.y(), rung.z() + ends.get(2).z());
      assertEquals(behind, up.behind(up.floor()));
      assertTrue(main.lining().containsKey(behind));
    });
  }

  @Test
  void aLadderTakesAnotherWallWhereAPassageRunsOffTheRightOne() {
    var main = climbed("main", path(at(-10, 100, 0), at(10, 100, 0)), WIDE, 1, List.of(10));
    var branch = shape("z", path(at(0, 100, 10), at(0, 100, 3)), SMALL);
    var network = network(main, branch);
    var up = shaft(network, "main");
    assertEquals(Side.WEST, up.facing());
    assertEquals(-1, up.ladder().z());
    assertTrue(network.hangs(new Name("main"), up));
    assertEquals(Side.EAST, shaft(network(main), "main").facing());
  }

  @Test
  void aLadderTakesTheWallAheadWherePassagesRunOffBothSides() {
    var main = climbed("main", path(at(0, 100, 0), at(10, 100, 0)), SMALL, 1, List.of(10));
    var left = shape("y", path(at(10, 100, -6), at(10, 100, -1)), SMALL);
    var right = shape("z", path(at(10, 100, 6), at(10, 100, 1)), SMALL);
    var network = network(main, left, right);
    var up = shaft(network, "main");
    assertEquals(Side.NORTH, up.facing());
    assertEquals(at(11, up.floor(), 0), up.behind(up.floor()));
    assertTrue(network.hangs(new Name("main"), up));
  }

  @Test
  void noWallHoldsALadderWhereTheShaftStandsInAnotherConduit() {
    var main = shape("main", path(at(-10, 100, 0), at(10, 100, 0)), WIDE);
    var branch = climbed("z", path(at(0, 100, 0), at(0, 100, 10)), SMALL, 1, List.of(0));
    var network = network(main, branch);
    var z = new Name("z");
    assertTrue(branch.places().apply(0).stream().noneMatch(place -> network.hangs(z, place)));
    assertTrue(branch.places().apply(2).stream().anyMatch(place -> network.hangs(z, place)));
  }

  @Test
  void aWideShaftWithALadderStandsAgainstItsWall() {
    var main = climbed("a", path(at(0, 100, 0), at(10, 100, 0)), SMALL, 3, List.of(5));
    var up = shaft(network(main), "a");
    assertEquals(1, up.behind(up.floor()).z());
    assertEquals(-2, up.minZ());
    assertTrue(network(main).hangs(new Name("a"), up));
    var bare = shafted("a", path(at(0, 100, 0), at(10, 100, 0)), SMALL, 3, List.of(5));
    assertEquals(-1, bare.shafts().getFirst().minZ());
  }

  /// The rows are told of the others what the solve knows of them.
  @Test
  void theRowsAreToldOfTheOthersAndTheirShafts() {
    var main = shape("main", path(at(-10, 100, 0), at(10, 100, 0)), WIDE);
    var other = climbed("z", path(at(0, 100, 10), at(0, 100, 3)), SMALL, 1, List.of(2));
    var network = network(main, other);
    var foreign = network.shafts(new Name("z"));
    var asked =
        ConduitStructure.asked(
            List.of(main, other), new Name("main"), foreign, 120, Set.of(), List.of(), List.of());
    assertEquals(main.clear(), asked.clear());
    assertEquals(List.of(other.clear()), asked.peers());
    assertTrue(asked.closed().containsAll(other.lining().keySet()));
    var up = foreign.getFirst();
    assertTrue(asked.closed().containsAll(up.inside(120)));
    assertTrue(asked.closed().containsAll(up.around(120)));
    assertTrue(asked.thin().contains(at(up.minX(), 0, up.minZ())));
  }

  /// A wide shaft of another reaches past its passage, and the floor that it has there closes a
  /// face as its walls do.
  @Test
  void theFloorOfAnothersWideShaftClosesFaces() {
    var main = shape("main", path(at(-10, 100, 0), at(10, 100, 0)), WIDE);
    var other = climbed("z", path(at(0, 100, 20), at(0, 100, 10)), SMALL, 5, List.of(2));
    var foreign = network(main, other).shafts(new Name("z"));
    var asked =
        ConduitStructure.asked(
            List.of(main, other), new Name("main"), foreign, 120, Set.of(), List.of(), List.of());
    var under = foreign.getFirst().under();
    assertFalse(
        under.stream()
            .allMatch(at -> other.clear().contains(at) || other.lining().containsKey(at)));
    assertTrue(asked.closed().containsAll(under));
  }

  /// A lining two blocks thick closes an end with a cap two blocks deep.
  @Test
  void aCapIsAsThickAsTheWalls() {
    var layers = new ArrayList<>(ConduitSite.LAYERS);
    layers.addAll(ConduitSite.LAYERS);
    var size = new ConduitShape.Size(1, 2, layers, 0, 1);
    var main = shape("a", path(at(0, 100, 0), at(10, 100, 0)), size);
    assertTrue(main.lining().containsKey(at(11, 101, 0)));
    assertTrue(main.lining().containsKey(at(12, 101, 0)));
    assertFalse(main.lining().containsKey(at(13, 101, 0)));
  }

  /// An end faces the way that its leg runs further.
  @Test
  void aSlantingEndFacesTheAxisThatItRunsFurtherAlong() {
    var flat = along("a", 0, 10, 100, 0);
    var mostlyX = shape("a", path(at(0, 100, 0), at(10, 100, 4)), SMALL);
    var mostlyZ = shape("a", path(at(0, 100, 0), at(4, 100, 10)), SMALL);
    assertEquals(1, flat.ends().get(1).dx());
    assertEquals(1, mostlyX.ends().get(1).dx());
    assertEquals(0, mostlyX.ends().get(1).dz());
    assertEquals(0, mostlyZ.ends().get(1).dx());
    assertEquals(1, mostlyZ.ends().get(1).dz());
  }

  @Test
  void theAnswerDoesNotDependOnTheOrder() {
    var main = shape("main", path(at(10, 100, -10), at(10, 100, 10)), WIDE);
    var one = along("a", 0, 7, 101, 0);
    var forward = network(main, one);
    var backward = network(one, main);
    assertEquals(forward.opened(), backward.opened());
    assertEquals(forward.closed(), backward.closed());
    assertEquals(forward.clashes(), backward.clashes());
  }
}
