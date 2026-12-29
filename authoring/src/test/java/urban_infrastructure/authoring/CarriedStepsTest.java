package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Refusal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedSlotPoint;

/// The rules of [CarriedSteps] one at a time, over a deck written block by block: a lower stretch
/// and an upper one beside it, in the air over flat rock.
final class CarriedStepsTest {
  private final BridgeSite site = carrying();

  /// The layout of the bridge over the world with nothing of a test in it, for its slot places.
  private TypeLayout layout = lay();

  /// The deck along the bridge's stations, and the rest of the carried deck.
  private final Set<Position> stretch = new HashSet<>();

  private final Set<Position> beyond = new HashSet<>();

  /// The blocks that the bridge sets.
  private final Set<Position> bridge = new HashSet<>();

  private final Set<Position> cleared = new HashSet<>();

  private List<Supports.Below> crossed = List.of();

  /// A bridge of bents that carries a level road 3 wide.
  private static BridgeSite carrying() {
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    site.road.put("line", site.bridge.remove("path"));
    site.road.put("width", site.bridge.remove("width"));
    site.bridge.put("carries", "road");
    site.bridge.put("from", 0L);
    site.bridge.put("to", 40L);
    return site;
  }

  private TypeLayout lay() {
    return new BridgeStructure(BridgeDesign.read(site.problem(), site.problem().world())).lay();
  }

  /// A step up by `rise` from the lower stretch, at x 10 to 12, to the upper one, at x 13 to 15,
  /// with a max_step of 3. The bridge holds the lower one.
  private void step(long rise) {
    site.bridge.put("max_step", 3L);
    for (long x = 10; x <= 12; x++) {
      stretch.add(new Position(x, 64, 0));
    }
    for (long x = 13; x <= 15; x++) {
      stretch.add(new Position(x, 64 + rise, 0));
    }
    bridge.add(new Position(10, 63, 0));
  }

  /// The blocks under the upper side of the step, at x 13.
  private static List<Position> column(long... heights) {
    return java.util.Arrays.stream(heights).mapToObj(y -> new Position(13, y, 0)).toList();
  }

  /// Stone at a block and under it, so many blocks deep in all.
  private void stone(Position top, long deep) {
    for (long down = 0; down < deep; down++) {
      site.blocks.put(new Position(top.x(), top.y() - down, top.z()), "minecraft:stone");
    }
  }

  private BridgeDesign design() {
    BridgeDesign read = BridgeDesign.read(site.problem(), site.problem().world());
    var whole = new HashSet<>(stretch);
    whole.addAll(beyond);
    return new BridgeDesign(
        read.problem(),
        read.line(),
        read.type(),
        read.request(),
        read.asked(),
        read.keepOut(),
        read.inWater(),
        read.clearOverRoad(),
        read.clearOverWater(),
        crossed,
        new CarriedDeck.Cells(whole, stretch),
        read.hostSet(),
        read.ground(),
        read.declared(),
        read.world(),
        read.theirs(),
        read.walls());
  }

  private List<Position> closed() {
    var lowered =
        new Lowered(
            bridge.stream()
                .collect(
                    Collectors.toMap(
                        at -> at,
                        _ ->
                            new LoweredCell(
                                new BlockState("test:pier", Map.of()),
                                java.util.Optional.empty()))),
            Map.of());
    return CarriedSteps.of(design(), layout, lowered, () -> cleared);
  }

  @Test
  void fillsTheColumnOfTheHigherSideDownToTheLowerOne() {
    step(3);

    assertEquals(column(64, 65, 66), closed());
  }

  @Test
  void closesNoStepThatIsHigherThanMaxStep() {
    step(4);

    assertThrows(Refusal.class, this::closed);
  }

  /// The higher side of the step is past the bridge's stations, so no block goes under it.
  @Test
  void closesNoStepWhoseHigherSideIsBeyondTheStretch() {
    step(1);
    stretch.removeIf(at -> at.x() > 12);
    beyond.add(new Position(13, 65, 0));
    bridge.clear();

    assertThrows(Refusal.class, this::closed);
  }

  @Test
  void takesAStretchAsHeldThatTheDeckGoesOnFrom() {
    step(3);
    beyond.add(new Position(16, 67, 0));

    assertEquals(List.of(), closed());
  }

  @Test
  void setsNothingWhereTheDeckOrTheBridgeHasABlock() {
    step(3);
    // One block each side of the step, so that only the column at x 13 is closed.
    stretch.removeIf(at -> at.x() < 12 || at.x() > 13);
    beyond.add(new Position(13, 64, 0));

    assertEquals(column(65, 66), closed());

    beyond.clear();
    bridge.add(new Position(13, 64, 0));

    assertEquals(column(65, 66), closed());
  }

  /// Only ground keeps a step open. Sand and gravel fall, so they are none that a support bears on.
  @Test
  void closesTheStepBesideAStretchThatOnlyABlockOfSomebodyTouches() {
    step(3);
    var beside = new Position(16, 67, 0);
    stone(new Position(16, 66, 0), 4);
    for (String block :
        List.of(
            "minecraft:torch",
            "minecraft:stone_bricks",
            "minecraft:oak_fence",
            "minecraft:snow",
            "minecraft:water",
            "minecraft:sand")) {
      site.blocks.put(beside, block);
      assertEquals(column(64, 65, 66), closed(), block);
    }
  }

  /// Ground on the deck lies on it and holds nothing up, also a pile on the lower side that reaches
  /// the side of the upper stretch.
  @Test
  void closesTheStepBesideAStretchThatGroundOnlyLiesOn() {
    step(3);
    // A pile of two on the lower deck beside the upper stretch, and a block on that.
    for (Position at :
        List.of(
            new Position(12, 65, 1),
            new Position(15, 68, 0),
            new Position(12, 65, 0),
            new Position(12, 66, 0),
            new Position(12, 67, 0))) {
      site.blocks.put(at, "minecraft:stone");
    }

    assertEquals(column(64, 65, 66), closed());

    // The same where the deck is of stone and lies on more of it, so that only its being the deck
    // tells.
    stone(new Position(12, 64, 0), 2);

    assertEquals(column(64, 65, 66), closed());

    site.blocks.clear();
    stone(new Position(15, 66, 0), 5);

    assertEquals(List.of(), closed());
  }

  /// A walkway, a planter or a ledge is thinner than a bank or a cliff.
  @Test
  void takesGroundAsHoldingOnlyWithFourMoreBlocksOfItUnder() {
    step(3);
    var beside = new Position(16, 67, 0);

    stone(beside, 4);

    assertEquals(column(64, 65, 66), closed());

    stone(beside, 5);

    assertEquals(List.of(), closed());

    // Ground on as much of something built is no thicker than it is by itself.
    for (long y = 63; y <= 66; y++) {
      site.blocks.put(new Position(16, y, 0), "minecraft:stone_bricks");
    }

    assertEquals(column(64, 65, 66), closed());

    // Nor is the deck itself a block of the world, where it reads as ground.
    site.blocks.clear();
    stone(new Position(14, 67, 0), 5);

    assertEquals(column(64, 65, 66), closed());
  }

  /// A step too high to close leaves the stretch to what is against it.
  @Test
  void stopsForNoStretchThatABlockOfSomebodyTouches() {
    step(4);
    assertThrows(Refusal.class, this::closed);

    site.blocks.put(new Position(16, 68, 0), "minecraft:torch");

    assertEquals(List.of(), closed());
  }

  @Test
  void namesTheClearHeightThatKeepsAStepOpen() {
    step(3);
    site.settings.put("clear_over_road", 10L);
    crossed =
        List.of(
            new Supports.Below(
                new Name("lane"), Supports.Below.Kind.ROADWAY, List.of(new Position(13, 60, 0))));

    assertStopNames("clear_over_road");

    crossed = List.of();
    site.settings.put("clear_over_water", 10L);
    site.blocks.put(new Position(13, 60, 0), "minecraft:water");

    assertStopNames("clear_over_water");
  }

  private void assertStopNames(String setting) {
    String said = assertThrows(Refusal.class, this::closed).getMessage();
    assertTrue(
        said.endsWith(
                "as arch sets no block within "
                    + setting
                    + ". Set it lower, or use a type with a beam under the deck.")
            || said.endsWith(
                "as arch sets no block within "
                    + setting
                    + ". Set it lower, or give span a smaller"
                    + " value."),
        said);
    assertTrue(said.length() <= 200, said);
  }

  /// A leg with no bearing that ends in the air hangs from what is over it.
  @Test
  void takesNoLegThatEndsInTheAirForOneThatHolds() {
    site.types +=
        """
        bridge_type hung {
          supports = [ { part = leg at = 1/2 side = both bearing = none down = 6 } ]
          abutments = none
        }
        """;
    site.bridge.put("type", "hung");
    layout = lay();
    Set<Position> legs =
        layout.members().supports().stream()
            .flatMap(support -> support.cells().stream())
            .collect(Collectors.toSet());
    Position leg =
        legs.stream()
            .max(
                java.util.Comparator.comparingLong(Position::z)
                    .thenComparingLong(Position::y)
                    .thenComparingLong(Position::x))
            .orElseThrow();
    var low = new Position(leg.x(), leg.y(), leg.z() + 1);
    var high = new Position(leg.x() + 1, leg.y() + 1, leg.z() + 1);
    stretch.add(low);
    stretch.add(high);
    bridge.addAll(legs);
    bridge.add(new Position(high.x() + 1, high.y(), high.z()));

    assertEquals(List.of(new Position(high.x(), low.y(), high.z())), closed());

    // Ground where the bridge sets a block does not stay, so it holds nothing.
    stone(leg, 5);

    assertEquals(List.of(new Position(high.x(), low.y(), high.z())), closed());
    site.blocks.clear();

    // On firm ground it stands after all, and holds the side against it.
    long foot =
        legs.stream()
            .filter(at -> at.x() == leg.x() && at.z() == leg.z())
            .mapToLong(Position::y)
            .min()
            .orElseThrow();
    site.blocks.put(new Position(leg.x(), foot - 1, leg.z()), "minecraft:stone");

    assertEquals(List.of(), closed());
  }

  /// The block is that of the cap where any support has one, and else of what the type does have.
  @Test
  void takesTheStepBlockFromWhatTheTypeHas() {
    assertEquals(
        "test:cap",
        stepBlock(
            "later_cap",
            """
            supports = [
              { part = pier at = 1/4 side = both },
              { part = leg at = 3/4 side = both cap = cap cap_deep = 2 }
            ]
            """));
    assertEquals(
        "test:beam",
        stepBlock(
            "railed",
            "guides = [ { name = rail side = both up = 1 part = beam } ]\nabutments = none\n"));
  }

  private String stepBlock(String name, String records) {
    site.types += "bridge_type " + name + " {\n" + records + "}\n";
    site.bridge.put("type", name);
    return lay()
        .closing(List.of(new Position(13, 64, 0)))
        .cells()
        .getLast()
        .part()
        .content()
        .block();
  }

  @Test
  void takesABlockOfTheWorldAsHoldingAStretchOnlyWhereThePlanLeavesIt() {
    step(3);
    stone(new Position(16, 67, 0), 5);

    assertEquals(List.of(), closed());

    cleared.add(new Position(16, 67, 0));

    assertEquals(column(64, 65, 66), closed());
  }

  /// With a max_step over 1 a block of the column can touch neither side of the step. No room is
  /// kept over water here, so that only the block itself decides.
  @Test
  void replacesAirAndPlantsAndNoOtherBlockOfTheWorld() {
    step(3);
    site.settings.put("clear_over_water", 0L);
    var middle = new Position(13, 65, 0);
    // Something beside the top of the column, so that it holds whatever the middle keeps.
    bridge.add(new Position(13, 66, 1));

    site.blocks.put(middle, "minecraft:short_grass");
    assertEquals(column(64, 65, 66), closed());

    site.blocks.put(middle, "minecraft:snow");
    assertEquals(column(64, 65, 66), closed());

    site.blocks.put(middle, "minecraft:stone");
    assertEquals(column(64, 66), closed());

    site.blocks.put(middle, "minecraft:water");
    assertEquals(column(64, 66), closed());

    site.blocks.remove(middle);
    site.plants.put(middle, new BlockState("minecraft:oak_leaves", Map.of("waterlogged", "false")));
    assertEquals(column(64, 65, 66), closed());

    site.plants.put(middle, new BlockState("minecraft:oak_leaves", Map.of("waterlogged", "true")));
    assertEquals(column(64, 66), closed());
  }

  /// A plant in the column is replaced, so it holds nothing.
  @Test
  void doesNotTakeABlockThatItFillsForOneThatHolds() {
    step(3);
    bridge.clear();
    site.blocks.put(new Position(13, 65, 0), "minecraft:short_grass");

    assertThrows(Refusal.class, this::closed);
  }

  @Test
  void keepsTheClearHeightOverARoadAndOverWater() {
    step(3);
    bridge.add(new Position(13, 66, 1));
    site.settings.put("clear_over_road", 2L);
    crossed =
        List.of(
            new Supports.Below(
                new Name("lane"), Supports.Below.Kind.ROADWAY, List.of(new Position(13, 62, 0))));

    assertEquals(column(65, 66), closed());

    crossed = List.of();
    site.settings.put("clear_over_water", 3L);
    site.blocks.put(new Position(13, 61, 0), "minecraft:water");

    assertEquals(column(65, 66), closed());
  }

  @Test
  void setsNothingAtThePlaceOfASlot() {
    // A type with slots under its beam, which a carried deck's parapet slots are not.
    site.types +=
        """
        bridge_type lamps {
          guides = [
            { name = edge side = both },
            { name = beam base = soffit up = -1 part = beam }
          ]
          supports = [ { part = leg every = 8 side = both footing = footing } ]
          slots = [ { name = lamp follows = beam up = -2 } ]
        }
        """;
    site.bridge.put("type", "lamps");
    layout = lay();
    step(3);
    Position place =
        layout.line().pointLists().stream()
            .flatMap(List::stream)
            .map(SolvedSlotPoint::at)
            .findFirst()
            .orElseThrow();
    // The same step with the place in the middle of the column.
    stretch.clear();
    bridge.clear();
    var low = new Position(place.x() - 1, place.y() - 1, place.z());
    var high = new Position(place.x(), place.y() + 2, place.z());
    stretch.add(low);
    stretch.add(high);
    bridge.add(new Position(low.x(), low.y() - 1, low.z()));
    bridge.add(new Position(place.x(), place.y() + 1, place.z() + 1));

    assertEquals(
        Stream.of(-1, 1).map(up -> new Position(place.x(), place.y() + up, place.z())).toList(),
        closed());
  }
}
