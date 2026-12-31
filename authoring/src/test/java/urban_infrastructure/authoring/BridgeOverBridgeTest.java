package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;

/// Where one of two bridges crosses the road that the other carries, the blocks of each under the
/// deck of the other bar only what a support fills itself.
class BridgeOverBridgeTest {
  private static final Name LANE = new Name("lane");

  private static final Name ROAD = new Name("road");

  /// A bridge of bents over a road, beside another bridge called `lane`.
  private static BridgeSite over() {
    var site = BridgeSite.straight("std_bents", 40);
    site.bridge.put("width", 5L);
    site.bridge.put("crosses", List.of("road"));
    saveRoad(site);
    site.peers.put("lane", site.lane);
    return site;
  }

  /// A bridge of bents that carries the site's road, with another bridge called `lane`.
  private static BridgeSite carrying() {
    var site = BridgeSite.straight("std_bents", 40);
    site.road.put("line", site.bridge.remove("path"));
    site.bridge.remove("width");
    site.road.put("width", 5L);
    site.bridge.put("carries", "road");
    site.peers.put("lane", site.lane);
    return site;
  }

  /// Gives the site's road a line well off the bridge and a solved file that says it has no blocks.
  private static void saveRoad(BridgeSite site) {
    site.road.put("line", List.of(new Position(0, 20, 40), new Position(40, 20, 40)));
    site.road.put("width", 1L);
    var inputs = new SolvedInputs(ROAD, SolvedExample.digest(1));
    site.roadFiles.put("solved", SolvedWriter.write(1, inputs, null, null, List.of()));
  }

  private static void put(BridgeSite site, Position at) {
    site.blocks.put(at, "minecraft:stone_bricks");
    site.builders.put(at, new Builder(LANE, false));
  }

  private static String said(BridgeSite site) {
    var outcome = site.solve();
    return outcome instanceof Stopped stopped ? stopped.summary() : ((Solution) outcome).summary();
  }

  private static Supports.Answer.Placed placed(TypeSupports.Settled settled) {
    return assertInstanceOf(
        Supports.Answer.Placed.class, settled.answer(), () -> settled.answer().toString());
  }

  private static int station(BridgeSite site) {
    return placed(site.trial()).places().getFirst().station();
  }

  /// A block in a column under a cap, which no support fills.
  private static Position underCap(BridgeSite site) {
    return new Position(station(site), 50, 0);
  }

  @Test
  void passesOverTheBlocksOfTheBridgeThatCarriesACrossedRoad() {
    var site = over();
    site.lane.put("carries", "road");
    put(site, underCap(over()));

    assertEquals(said(over()), said(site));
    assertEquals(placed(over().trial()), placed(site.trial()));
  }

  @Test
  void passesUnderTheBlocksOfTheBridgeThatCrossesTheRoadItCarries() {
    var site = carrying();
    site.lane.put("crosses", List.of("road"));
    put(site, underCap(carrying()));

    assertEquals(said(carrying()), said(site));
    assertEquals(placed(carrying().trial()), placed(site.trial()));
  }

  @Test
  void keepsTheColumnBarredUnderABridgeThatCrossesAnotherRoad() {
    var site = carrying();
    site.lane.put("crosses", List.of("street"));
    put(site, underCap(carrying()));

    assertNotEquals(said(carrying()), said(site));
    assertNotEquals(placed(carrying().trial()), site.trial().answer());
  }

  @Test
  void keepsTheColumnBarredUnderABridgeThatCarriesNoCrossedRoad() {
    var site = over();
    put(site, underCap(over()));

    assertNotEquals(said(over()), said(site));
    assertNotEquals(placed(over().trial()), site.trial().answer());
  }

  @Test
  void looksAtEveryBlockWithinTheHeightsThatTheSupportFills() {
    var site = over();
    site.lane.put("carries", "road");
    var wanted = station(over());
    put(site, new Position(wanted, 50, 2));

    assertNotEquals(said(over()), said(site));
    // The support gives way in the search, so no later check of its cells has to stop the solve.
    assertNotEquals(wanted, station(site));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void doesNotTakeTheColumnForFreeWhereTheTrialCannotReadTheBridge(boolean carried) {
    var site = carried ? carrying() : over();
    var at = underCap(carried ? carrying() : over());
    put(site, at);
    site.hidden.add(LANE);

    assertEquals(new Supports.Answer.Unknown(LANE, at), site.trial().answer());
  }

  @Test
  void answersForABridgeThatCarriesAndCrossesNothingBesideOneItCannotRead() {
    var site = BridgeSite.straight("std_bents", 40);
    site.peers.put("lane", site.lane);
    put(site, underCap(BridgeSite.straight("std_bents", 40)));
    site.hidden.add(LANE);

    var answer = site.trial().answer();
    assertFalse(answer instanceof Supports.Answer.Unknown, answer::toString);
  }

  /// The blocks of a bridge beside refuse a support that they are level with. A road that bars the
  /// same support leaves it out without them, so naming the bridge must do no worse.
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void putsTheBarOfARoadBeforeTheBlocksOfABridgeBeside(boolean tunnel) {
    var site = BridgeSite.straight("std_piers", 40);
    saveRoad(site);
    var inputs = new SolvedInputs(LANE, SolvedExample.digest(1));
    site.laneFiles.put("solved", SolvedWriter.write(1, inputs, null, null, saved(slab(50))));
    site.peers.put("lane", site.lane);
    var road = new Supports.Below(ROAD, Supports.Below.Kind.ROADWAY, slab(40));
    var beside = new Supports.Below(LANE, Supports.Below.Kind.BESIDE, slab(50));
    var lining = new Supports.Below(LANE, Supports.Below.Kind.BUILT, slab(50));

    var alone = settle(site, List.of(road));

    assertTrue(placed(alone).places().stream().anyMatch(Supports.Place::leftOut));
    if (tunnel) {
      var refused =
          assertInstanceOf(
              Supports.Answer.Refused.class, settle(site, List.of(road, lining)).answer());
      assertEquals("built", refused.rejections().getFirst().reason());
    } else {
      assertEquals(alone.answer(), settle(site, List.of(road, beside)).answer());
    }
  }

  /// Cells across stations 9 to 23, which is every place of the pier wanted at 16.
  private static List<Position> slab(int height) {
    var cells = new ArrayList<Position>();
    for (int x = 9; x <= 23; x++) {
      for (int z = -1; z <= 1; z++) {
        cells.add(new Position(x, height, z));
      }
    }
    return cells;
  }

  private static List<SolvedCell> saved(List<Position> cells) {
    return cells.stream().map(at -> new SolvedCell(at, null, SolvedExample.DECK)).toList();
  }

  private static TypeSupports.Settled settle(BridgeSite site, List<Supports.Below> below) {
    var beside =
        below.stream()
            .filter(one -> one.kind() == Supports.Below.Kind.BESIDE)
            .map(Supports.Below::name)
            .collect(Collectors.toSet());
    var design = site.design();
    return TypeSupports.of(design.type(), design.request())
        .settle(design.problem(), design.world(), Set.of(), below, false, beside, Optional.empty());
  }
}
