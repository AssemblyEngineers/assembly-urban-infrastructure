package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/// The steps of the top of a bridge's supports: where they are, which way their rims turn, who has
/// a block that two of them reach, and that everything about a support counts them.
final class SupportHeadTest {
  private static final List<String> FACINGS = List.of("north", "east", "south", "west");
  private static final Set<String> HEAD =
      Set.of("test:flare", "test:neck", "test:other", "test:lip", "test:nib", "test:ledge");

  /// Roles that the kit writes as they stand at the end and at the right-hand corner of a line
  /// running east: stairs turned toward the column, and a slab.
  private static final Map<String, BlockState> WRITTEN =
      Map.of(
          "lip", stair("test:lip", "west", "straight"),
          "nib", stair("test:nib", "west", "outer_right"),
          "ledge", new BlockState("test:ledge", Map.of("type", "top")));

  private static final String TWO_STEPS =
      """
      { support = pier part = flare edge = lip corner = nib deep = 2 out = 2 },
      { support = pier part = neck edge = ledge out = 1 }
      """;

  private static final String ONE_PIER =
      "{ name = pier part = leg at = 1/2 side = center long = 1 wide = 1 }";

  private static BlockState stair(String block, String facing, String shape) {
    return new BlockState(block, Map.of("facing", facing, "half", "top", "shape", shape));
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  private static Kit kit() {
    Kit plain = TypeSite.kit();
    return (Kit)
        Proxy.newProxyInstance(
            Kit.class.getClassLoader(),
            new Class<?>[] {Kit.class},
            (_, method, arguments) -> {
              if (method.getName().equals("role")) {
                BlockState written = WRITTEN.get(((Name) arguments[0]).text());
                if (written != null) {
                  return written;
                }
              }
              return method.invoke(plain, arguments);
            });
  }

  private static String type(String supports, String heads, String more) {
    return "bridge_type t {\n  max_span = 96\n  supports = [ "
        + supports
        + " ]\n  heads = [ "
        + heads
        + " ]\n"
        + more
        + "}\n";
  }

  /// The layout of a type on a line over level ground at 40.
  private static TypeLayout layout(
      String type, long width, List<Position> corners, List<Long> radii) {
    var types = TypeText.read(type);
    StructureType read = StructureType.read(TypeSite.problem(types), new Name("t"), BRIDGE);
    var request =
        new TypeRequest(
            TypeSite.line(corners, radii),
            forms -> EngineLowering.lower(EngineSite.BOX, forms),
            kit(),
            Ground.level(40),
            TypeSite.ROLES,
            TypeDeck.section(new Name("deck_" + width)),
            TypeRequest.Choices.none());
    return TypeLayout.lay(read, request);
  }

  /// The blocks that a type lays on a line over level ground at 40.
  private static Map<Position, BlockState> lay(
      String type, long width, List<Position> corners, List<Long> radii) {
    var forms = layout(type, width, corners, radii).forms();
    var lowered = (Lowered) EngineLowering.lower(EngineSite.BOX, forms);
    var blocks = new HashMap<Position, BlockState>();
    lowered.cells().forEach((at, cell) -> blocks.put(at, cell.state()));
    return blocks;
  }

  private static Map<Position, BlockState> lay(String type, long width, Position end) {
    return lay(type, width, List.of(at(0, 64, 0), end), List.of(0L, 0L));
  }

  private static Map<Position, BlockState> head(Map<Position, BlockState> blocks) {
    var head = new HashMap<>(blocks);
    head.values().removeIf(state -> !HEAD.contains(state.block()));
    return head;
  }

  /// The highest block of a column that is of the support.
  private static long top(Map<Position, BlockState> blocks, long x, long z) {
    return blocks.entrySet().stream()
        .filter(cell -> cell.getKey().x() == x && cell.getKey().z() == z)
        .filter(cell -> HEAD.contains(cell.getValue().block()))
        .mapToLong(cell -> cell.getKey().y())
        .max()
        .orElseThrow();
  }

  /// A step `reach` out around a column, as it is expected on a line along x or z.
  private static void step(
      Map<Position, BlockState> expected,
      Position column,
      long y,
      int reach,
      String part,
      String edge,
      String corner) {
    for (int dx = -reach; dx <= reach; dx++) {
      for (int dz = -reach; dz <= reach; dz++) {
        boolean aside = Math.abs(dx) == reach;
        boolean ahead = Math.abs(dz) == reach;
        BlockState state = new BlockState("test:" + part, Map.of());
        if (aside && ahead && corner != null) {
          // The corner faces west at the south-east, and turns with the compass from there.
          int turns = dx > 0 ? (dz > 0 ? 0 : 3) : (dz > 0 ? 1 : 2);
          state = turned(WRITTEN.get(corner), turns);
        } else if (aside != ahead) {
          int turns = aside ? (dx > 0 ? 0 : 2) : (dz > 0 ? 1 : 3);
          state = turned(WRITTEN.get(edge), turns);
        }
        expected.put(at(column.x() + dx, y, column.z() + dz), state);
      }
    }
  }

  private static BlockState turned(BlockState written, int turns) {
    if (!written.properties().containsKey("facing")) {
      return written;
    }
    var properties = new HashMap<>(written.properties());
    int facing = FACINGS.indexOf(properties.get("facing"));
    properties.put("facing", FACINGS.get((facing + turns) % 4));
    return new BlockState(written.block(), properties);
  }

  /// The four directions of a line, so that each side of a step is each side of the line once.
  @ParameterizedTest
  @CsvSource({"40,0,0,0", "0,40,0,0", "0,0,40,0", "0,0,0,40"})
  void laysEachStepUnderTheOneAboveWithItsRimsTurned(long toX, long toZ, long fromX, long fromZ) {
    var line = List.of(at(fromX, 64, fromZ), at(toX, 64, toZ));
    var blocks = lay(type(ONE_PIER, TWO_STEPS, ""), 9, line, List.of(0L, 0L));
    var column = at((fromX + toX) / 2, 0, (fromZ + toZ) / 2);
    long top = top(blocks, column.x(), column.z());

    var expected = new HashMap<Position, BlockState>();
    step(expected, column, top, 2, "flare", "lip", "nib");
    step(expected, column, top - 1, 2, "flare", "lip", "nib");
    step(expected, column, top - 2, 1, "neck", "ledge", null);
    assertEquals(expected, head(blocks));

    // Nothing is open between the column, the steps and the deck.
    for (long y = 41; y <= top - 3; y++) {
      assertEquals("test:leg", blocks.get(at(column.x(), y, column.z())).block(), "at " + y);
    }
    var soffit = blocks.get(at(column.x(), top + 1, column.z())).block();
    assertTrue(!HEAD.contains(soffit) && !soffit.equals("test:leg"), soffit);
  }

  @Test
  void reachesAlongAndAcrossAsFarAsWrittenForEachSide() {
    var blocks =
        lay(
            type(
                ONE_PIER,
                "{ support = pier part = flare edge = lip out = 2 along = 0 outward = 3 }",
                ""),
            9,
            at(40, 64, 0));

    long top = top(blocks, 20, 0);
    var expected = new HashMap<Position, BlockState>();
    expected.put(at(20, top, 0), new BlockState("test:flare", Map.of()));
    // The leg in the middle goes to the right, so outward is south on a line running east.
    for (int z = 1; z <= 3; z++) {
      expected.put(
          at(20, top, z),
          z == 3 ? turned(WRITTEN.get("lip"), 1) : new BlockState("test:flare", Map.of()));
    }
    for (int z = -2; z <= -1; z++) {
      expected.put(
          at(20, top, z),
          z == -2 ? turned(WRITTEN.get("lip"), 3) : new BlockState("test:flare", Map.of()));
    }
    assertEquals(expected, head(blocks));
  }

  @Test
  void cutsAStepAtTheOutermostColumnsOfTheDeckAndAtTheEndOfTheBridge() {
    var blocks =
        lay(
            type(
                "{ name = pier part = leg at = 0 side = center long = 1 wide = 1 }",
                "{ support = pier part = flare out = 6 }",
                ""),
            5,
            at(40, 64, 0));

    var head = head(blocks).keySet();
    assertEquals(
        Set.of(-2L, -1L, 0L, 1L, 2L),
        head.stream().map(Position::z).collect(java.util.stream.Collectors.toSet()));
    assertEquals(0, head.stream().mapToLong(Position::x).min().orElseThrow());
    assertEquals(6, head.stream().mapToLong(Position::x).max().orElseThrow());
  }

  @Test
  void endsAStepOfAShortLegWhereItsFootIs() {
    var blocks =
        lay(
            type(ONE_PIER, "{ support = pier part = flare deep = 40 out = 1 }", ""),
            9,
            at(40, 64, 0));

    var heights = head(blocks).keySet().stream().mapToLong(Position::y).summaryStatistics();
    assertEquals(41, heights.getMin());
    assertEquals(9 * (heights.getMax() - 40), head(blocks).size());
  }

  static Stream<Arguments> legs() {
    var straight = List.of(at(0, 64, 0), at(40, 64, 0));
    var diagonal = List.of(at(0, 64, 0), at(40, 64, 40));
    var slant = List.of(at(0, 64, 0), at(40, 64, 17));
    var bent = List.of(at(0, 64, 0), at(40, 64, 0), at(40, 64, 40));
    var climbing = List.of(at(0, 64, 0), at(40, 72, 0));
    var lines = new ArrayList<Arguments>();
    var none = List.of(0L, 0L);
    for (var more : List.of("", "  underside = belly\n  underside_deep = 3\n")) {
      for (var cap : List.of("", " cap = cap cap_deep = 2")) {
        for (var side : List.of("center", "both across = -2")) {
          lines.add(Arguments.of(straight, none, side, cap, more));
          lines.add(Arguments.of(diagonal, none, side, cap, more));
          lines.add(Arguments.of(slant, none, side, cap, more));
          lines.add(Arguments.of(bent, List.of(0L, 16L, 0L), side, cap, more));
          lines.add(Arguments.of(climbing, none, side, cap, more));
        }
      }
    }
    return lines.stream();
  }

  /// Supports all along a line, so that some stand on a straight part and some in a bend or on a
  /// slant, and two legs either follow the line or stand square.
  @ParameterizedTest
  @MethodSource("legs")
  void keepsEveryStepUnderTheStructureWithNothingOpen(
      List<Position> corners, List<Long> radii, String side, String cap, String more) {
    var supports = "{ name = pier part = leg every = 8 side = " + side + cap + " }";
    var blocks = lay(type(supports, TWO_STEPS, more), 11, corners, radii);
    var without = lay(type(supports, "", more), 11, corners, radii);

    var head = head(blocks);
    assertNotEquals(Map.of(), head);
    var deck = new HashMap<Position, Long>();
    without.forEach((at, state) -> {
      if (!state.block().equals("test:leg") && !state.block().equals("test:cap")) {
        deck.merge(at(at.x(), 0, at.z()), at.y(), Math::min);
      }
    });
    var added = new HashSet<>(blocks.keySet());
    added.removeAll(without.keySet());
    for (Position block : added) {
      var lowest = deck.get(at(block.x(), 0, block.z()));
      assertTrue(lowest != null && block.y() < lowest, "added " + block);
    }
    // Nothing that stood without the steps is gone, and only the support's own blocks changed.
    without.forEach((at, state) -> {
      var now = blocks.get(at);
      assertTrue(now != null, "gone " + at);
      if (!now.equals(state)) {
        assertEquals("test:leg", state.block(), "changed " + at);
      }
    });
    // Each column of a leg and its steps is whole, and on a level line a step reaches the cap or,
    // without one, the deck.
    var stacks = new HashMap<Position, TreeSet<Long>>();
    blocks.forEach((at, state) -> {
      if (!deck.containsKey(at(at.x(), 0, at.z())) || at.y() < deck.get(at(at.x(), 0, at.z()))) {
        stacks.computeIfAbsent(at(at.x(), 0, at.z()), _ -> new TreeSet<>()).add(at.y());
      }
    });
    var caps =
        blocks.entrySet().stream()
            .filter(cell -> cell.getValue().block().equals("test:cap"))
            .mapToLong(cell -> cell.getKey().y())
            .min();
    head.keySet().stream()
        .map(block -> at(block.x(), 0, block.z()))
        .distinct()
        .forEach(column -> {
          var stack = stacks.get(column);
          assertEquals(stack.last() - stack.first() + 1, stack.size(), "open at " + column);
          if (corners.getFirst().y() == corners.getLast().y()) {
            long held = caps.isPresent() ? caps.getAsLong() : deck.get(column);
            long top =
                head.keySet().stream()
                    .filter(block -> block.x() == column.x() && block.z() == column.z())
                    .mapToLong(Position::y)
                    .max()
                    .orElseThrow();
            assertTrue(top + 1 == held || stack.contains(top + 1), "open over " + column);
          }
        });
  }

  /// A rim's stair faces its column, on a bend and a slant too.
  @ParameterizedTest
  @CsvSource({"40,40,0", "40,17,0", "17,40,0", "40,40,16", "-40,23,0", "-23,-40,0"})
  void turnsTheRimsTowardTheColumnOnAnyLine(long x, long z, long radius) {
    var corners =
        radius == 0
            ? List.of(at(0, 64, 0), at(x, 64, z))
            : List.of(at(0, 64, 0), at(x, 64, 0), at(x, 64, z));
    var radii = radius == 0 ? List.of(0L, 0L) : List.of(0L, radius, 0L);
    var blocks =
        lay(
            type(
                "{ name = pier part = leg every = 10 side = center }",
                "{ support = pier part = flare edge = lip corner = nib out = 2 }",
                ""),
            11,
            corners,
            radii);

    var columns =
        blocks.entrySet().stream()
            .filter(cell -> cell.getValue().block().equals("test:leg"))
            .map(cell -> at(cell.getKey().x(), 0, cell.getKey().z()))
            .collect(java.util.stream.Collectors.toSet());
    var faced = new HashSet<String>();
    var wrong = new ArrayList<String>();
    head(blocks)
        .forEach((block, state) -> {
          String facing = state.properties().get("facing");
          if (facing == null) {
            return;
          }
          faced.add(facing);
          boolean toward =
              columns.stream()
                  .filter(column -> Math.abs(column.x() - block.x()) <= 4)
                  .filter(column -> Math.abs(column.z() - block.z()) <= 4)
                  .anyMatch(column -> ahead(facing, block, column) > 0);
          if (!toward) {
            wrong.add(block + " faces " + facing);
          }
        });
    assertEquals(List.of(), wrong);
    assertEquals(4, faced.size(), faced.toString());
  }

  private static long ahead(String facing, Position from, Position to) {
    return switch (facing) {
      case "north" -> from.z() - to.z();
      case "south" -> to.z() - from.z();
      case "east" -> to.x() - from.x();
      default -> from.x() - to.x();
    };
  }

  /// The left leg's step reaches the column between the two legs from the north, and the right
  /// leg's from the south.
  @Test
  void givesTheLeftLegABlockThatTheStepsOfBothLegsReach() {
    var blocks =
        lay(
            type(
                "{ name = pier part = leg at = 1/2 side = both across = -2 long = 1 wide = 1 }",
                "{ support = pier part = flare edge = lip out = 3 along = 0 }",
                ""),
            11,
            at(40, 64, 0));

    long top = top(blocks, 20, 0);
    assertEquals(turned(WRITTEN.get("lip"), 1), blocks.get(at(20, top, 0)));
  }

  @ParameterizedTest
  @CsvSource({"flare,other", "other,flare"})
  void givesTheSupportWrittenFirstABlockThatTwoStepsReach(String first, String second) {
    var blocks =
        lay(
            type(
                "{ name = one part = leg at = 1/2 side = center long = 1 wide = 1 },"
                    + "{ name = two part = leg at = 11/20 side = center long = 1 wide = 1 }",
                "{ support = two part = "
                    + second
                    + " out = 1 },"
                    + "{ support = one part = "
                    + first
                    + " out = 1 }",
                ""),
            9,
            at(40, 64, 0));

    long top = top(blocks, 20, 0);
    for (int z = -1; z <= 1; z++) {
      assertEquals("test:" + first, blocks.get(at(21, top, z)).block());
      assertEquals("test:" + second, blocks.get(at(23, top, z)).block());
    }
  }

  private static BridgeSite site(String supports, String heads) {
    BridgeSite site = BridgeSite.straight("t", 40);
    retype(site, type(supports, heads, ""));
    site.bounds = new Box(at(-128, 0, -128), at(191, 127, 191));
    site.engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
    site.bridge.put("width", 9L);
    return site;
  }

  private static void retype(BridgeSite site, String type) {
    site.types = TypeSources.library() + "\n" + type;
    site.typeSaved = type;
  }

  private static Map<Position, String> built(BridgeSite site) {
    site.build(site.accept(site.solved()));
    return site.changes();
  }

  /// Hills under one side of the steps and water under the other.
  @Test
  void keepsStepsOutOfTheGroundAndTheWater() {
    var steps = "{ support = pier part = flare deep = 6 out = 3 }";
    BridgeSite plain = site(ONE_PIER, "");
    BridgeSite headed = site(ONE_PIER, steps);
    for (BridgeSite site : List.of(plain, headed)) {
      site.ground = (x, _) -> x > 20 ? 60 + (x - 20) : 40;
      for (long x = 10; x <= 19; x++) {
        for (long y = 41; y <= 59; y++) {
          site.blocks.put(at(x, y, 0), "minecraft:water");
        }
      }
      site.settings.put("clear_over_water", 0L);
      site.bridge.put("in_water", 1);
    }

    var before = built(plain);
    var after = built(headed);

    var added = new HashSet<>(after.keySet());
    added.removeAll(before.keySet());
    assertNotEquals(Set.of(), added);
    assertEquals(
        List.of(),
        added.stream()
            .filter(
                block -> block.y() >= 64 || block.y() <= headed.ground.applyAsLong(block.x(), 0))
            .toList());
  }

  @ParameterizedTest
  @CsvSource({"false", "true"})
  void changesOnlyTheSupportsOfABuiltBridgeAndGivesThemBack(boolean capped) {
    String pier =
        "{ name = pier part = leg every = 12 side = both across = -1"
            + (capped ? " cap = cap cap_deep = 2" : "")
            + " }";
    BridgeSite site = site(pier, "");
    Map<Position, String> plain = built(site);

    retype(site, type(pier, TWO_STEPS, ""));
    Solution first = site.solved();
    site.build(site.accept(first));
    Map<Position, String> headed = site.changes();

    assertEquals(built(site(pier, TWO_STEPS)), headed);
    var changed = new HashSet<>(plain.entrySet());
    changed.addAll(headed.entrySet());
    changed.removeIf(cell -> plain.entrySet().contains(cell) && headed.entrySet().contains(cell));
    assertNotEquals(Set.of(), changed);
    assertEquals(List.of(), changed.stream().filter(cell -> cell.getKey().y() >= 64).toList());
    Solution again = site.solved();
    assertEquals(first.data(), again.data());
    assertEquals(headed, built(site));

    retype(site, type(pier, "", ""));
    assertEquals(plain, built(site));

    retype(site, type(pier, TWO_STEPS, ""));
    built(site);
    site.bridge.put("remove", 1);
    assertEquals(Map.of(), built(site));
  }

  /// Under a cap a step starts below the cap, and what bars it there is told with its columns.
  @Test
  void judgesAStepUnderACapWhereItIsLaid() {
    var pier =
        "{ name = pier part = leg at = 1/2 side = center long = 1 wide = 1 within = 0 cap = cap"
            + " cap_deep = 2 }";
    var steps = "{ support = pier part = flare out = 3 }";
    var step =
        built(site(pier, steps)).entrySet().stream()
            .filter(block -> block.getValue().equals("test:flare"))
            .map(Map.Entry::getKey)
            .max(java.util.Comparator.comparingLong(Position::x))
            .orElseThrow();
    BridgeSite plain = site(pier, "");
    BridgeSite headed = site(pier, steps);
    for (BridgeSite site : List.of(plain, headed)) {
      var kept = new Box(step, step);
      site.protections.add(kept);
      // A trial is of a new bridge.
      site.newProtections.add(kept);
    }

    assertInstanceOf(Supports.Answer.Placed.class, plain.trial().answer());
    plain.solved();
    var refused = assertInstanceOf(Supports.Answer.Refused.class, headed.trial().answer());
    var box = refused.rejections().getFirst().box();
    assertEquals(step.x(), box.max().x(), box.toString());
    headed.stopped();
  }

  /// A road or water that only a step of a support is over, close under it.
  @ParameterizedTest
  @CsvSource({"clear_over_road", "clear_over_water"})
  void countsTheStepsInTheClearHeightOverWhatPassesBelow(String setting) {
    // A support that may not move away from what passes below.
    var pier = "{ name = pier part = leg at = 1/2 side = center long = 1 wide = 1 within = 0 }";
    var steps = "{ support = pier part = flare deep = 4 out = 3 }";
    BridgeSite plain = site(pier, "");
    BridgeSite headed = site(pier, steps);
    for (BridgeSite site : List.of(plain, headed)) {
      site.settings.put(setting, 5L);
      if (setting.equals("clear_over_road")) {
        site.road.put("line", List.of(at(23, 56, -30), at(23, 56, 30)));
        site.road.put("width", 1L);
        site.bridge.put("crosses", List.of("road"));
        site.roadFiles.put("solved", BridgeSite.emptyRoadway("road"));
      } else {
        for (long z = -8; z <= 8; z++) {
          for (long y = 41; y <= 56; y++) {
            site.blocks.put(at(23, y, z), "minecraft:water");
          }
        }
      }
    }

    assertInstanceOf(Supports.Answer.Placed.class, plain.trial().answer());
    plain.solved();
    var refused = assertInstanceOf(Supports.Answer.Refused.class, headed.trial().answer());
    assertEquals(setting.replace("clear_", ""), refused.rejections().getFirst().reason());
    var told = headed.stopped().summary();
    assertEquals(
        setting.equals("clear_over_water"),
        told.contains("the top of a support would be too low over water"),
        told);
  }

  /// Water over the lower step only, which reaches past the one above: the step would turn it onto
  /// dry ground.
  @Test
  void countsTheStepsInTheRuleAboutWaterTurnedOntoDryGround() {
    var pier = "{ name = pier part = leg at = 1/2 side = center long = 1 wide = 1 within = 0 }";
    var steps =
        """
        { support = pier part = neck out = 1 },
        { support = pier part = flare out = 3 }
        """;
    BridgeSite plain = site(pier, "");
    BridgeSite headed = site(pier, steps);
    for (BridgeSite site : List.of(plain, headed)) {
      site.plants.put(at(23, 63, 0), new BlockState("minecraft:water", Map.of("level", "1")));
      site.blocks.put(at(24, 63, 0), "minecraft:water");
      // The deck asks no height over this water, so only the support can be refused for it.
      site.settings.put("clear_over_water", 0L);
    }

    assertInstanceOf(Supports.Answer.Placed.class, plain.trial().answer());
    plain.solved();
    var refused = assertInstanceOf(Supports.Answer.Refused.class, headed.trial().answer());
    assertEquals("turns_water", refused.rejections().getFirst().reason());
    var reason = headed.stopped().stops().getFirst().reason();
    assertTrue(reason.contains("a support would turn the water"), reason);
  }

  /// A support that repeats moves to a place where its steps are clear, and a trial finds that
  /// place too.
  @Test
  void movesASupportForItsStepsAsATrialDoes() {
    var pier = "{ name = pier part = leg every = 24 side = center long = 1 wide = 1 }";
    var steps = "{ support = pier part = flare deep = 4 out = 3 }";
    BridgeSite open = longSite(pier, "");
    long stood =
        columns(built(open), 41).stream().filter(x -> x > 0 && x < 80).sorted().findFirst().get();

    BridgeSite plain = longSite(pier, "");
    BridgeSite headed = longSite(pier, steps);
    // Past the column and under the far edge of its step.
    long road = stood + 3;
    for (BridgeSite site : List.of(plain, headed)) {
      site.settings.put("clear_over_road", 5L);
      site.road.put("line", List.of(at(road, 56, -30), at(road, 56, 30)));
      site.road.put("width", 1L);
      site.bridge.put("crosses", List.of("road"));
      site.roadFiles.put("solved", BridgeSite.emptyRoadway("road"));
    }

    var before = built(plain);
    assertInstanceOf(Supports.Answer.Placed.class, headed.trial().answer());
    var after = built(headed);

    assertTrue(columns(before, 41).contains(stood), columns(before, 41).toString());
    assertNotEquals(columns(before, 41), columns(after, 41));
    assertEquals(
        List.of(),
        after.keySet().stream()
            .filter(block -> block.x() == road && block.y() <= 61 && block.y() > 56)
            .toList());
  }

  private static BridgeSite longSite(String supports, String heads) {
    BridgeSite site = site(supports, heads);
    site.bridge.put("path", List.of(at(0, 64, 0), at(80, 64, 0)));
    return site;
  }

  private static Set<Long> columns(Map<Position, String> built, long height) {
    return built.keySet().stream()
        .filter(block -> block.y() == height)
        .map(Position::x)
        .collect(java.util.stream.Collectors.toSet());
  }

  @Test
  void leavesTheCellsOfTheBridgeBesideIt() {
    var pier = "{ name = pier part = leg every = 12 side = both across = -1 }";
    var steps = "{ support = pier part = flare out = 4 }";
    BridgeSite one = site(pier, steps);
    BridgeSite two = site(pier, steps);
    two.bridge.put("path", List.of(at(0, 64, 9), at(40, 64, 9)));
    Solution solution = one.solved();
    two.peers.put("lane", two.lane);
    two.laneFiles.put("solved", solution.data());
    two.bridge.put("beside", List.of("lane"));

    Map<Position, String> standing = built(one);
    Map<Position, String> laid = built(two);

    assertEquals(List.of(), laid.keySet().stream().filter(standing::containsKey).toList());
  }

  /// A step of a tower that reaches from over the road to under it is cut off at the road.
  @Test
  void keepsAStepBesideTheDeckOverTheRoad() {
    var type =
        """
        bridge_type t {
          max_span = 96
          guides = [ { name = cable side = both across = 2 up = 10 } ]
          supports = [ { name = mast part = tower at = 1/2 to = cable side = both across = 2 rise = 2 } ]
          heads = [ { support = mast part = flare out = 1 deep = 16 } ]
        }
        """;

    // What the head adds beside the mast, the column of which is there without it.
    var beside = head(lay(type, 3, at(48, 64, 0)));
    var plain = lay(type.replaceFirst("\n  heads = .*", ""), 3, at(48, 64, 0));
    beside.keySet().removeIf(block -> Math.abs(block.z()) <= 1 || plain.containsKey(block));

    assertEquals(65, beside.keySet().stream().mapToLong(Position::y).min().orElseThrow());
  }

  /// A leg that stands square in a bend turns its whole head by its middle station, so the rims
  /// that face one way make one straight side.
  @Test
  void turnsTheHeadOfASquareLegAsOneInABend() {
    var pier = "{ name = pier part = leg at = 1/2 side = center wide = 3 long = 5 }";
    var steps = "{ support = pier part = flare edge = lip out = 1 }";
    var corners = List.of(at(0, 64, 0), at(30, 64, 0), at(30, 64, 30));

    var sides =
        lay(type(pier, steps, ""), 7, corners, List.of(0L, 20L, 0L)).entrySet().stream()
            .filter(cell -> cell.getValue().block().equals("test:lip"))
            .collect(
                java.util.stream.Collectors.groupingBy(
                    cell -> cell.getValue().properties().get("facing")));

    assertEquals(Set.copyOf(FACINGS), sides.keySet());
    for (var side : sides.values()) {
      var xs = side.stream().map(cell -> cell.getKey().x()).distinct().count();
      var zs = side.stream().map(cell -> cell.getKey().z()).distinct().count();
      assertEquals(1, Math.min(xs, zs), side.toString());
    }
  }

  /// The checks hold a support to its cells, so those of its steps are told with its column.
  @Test
  void tellsTheCheckTheCellsOfTheStepsWithTheSupport() {
    var type = type(ONE_PIER, TWO_STEPS, "");
    var line = List.of(at(0, 64, 0), at(48, 64, 0));

    var told =
        layout(type, 3, line, List.of(0L, 0L)).members().supports().stream()
            .flatMap(support -> support.cells().stream())
            .collect(java.util.stream.Collectors.toSet());

    var missed = new HashSet<>(head(lay(type, 3, at(48, 64, 0))).keySet());
    missed.removeAll(told);
    assertEquals(Set.of(), missed);
  }

  /// A step gives way to every column, cap and footing, whichever support is written first. Each
  /// step is of its column's own part, so a head adds blocks and changes none.
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          3 | 48 | { name = pier part = leg every = 12 side = both cap = cap cap_deep = 2 footing = footing } | { support = pier part = leg edge = lip out = 1 }
          3 | 48 | { name = pier part = leg every = 16 side = both across = 1 } | { support = pier part = leg edge = lip corner = nib out = 2 }
          5 | 48 | { name = pier part = leg every = 3 } | { support = pier part = leg edge = lip corner = nib out = 2 }
          7 | 40 | { name = pier part = leg every = 8 }, { name = main part = cap at = 1/2 wide = 3 long = 3 } | { support = pier part = leg edge = lip out = 2 }, { support = main part = cap edge = nib out = 2 }
          7 | 40 | { name = main part = cap at = 1/2 wide = 3 long = 3 }, { name = pier part = leg every = 8 } | { support = pier part = leg edge = lip out = 2 }, { support = main part = cap edge = nib out = 2 }
          """)
  void takesNoBlockOfAColumnACapOrAFooting(long width, long length, String supports, String heads) {
    var plain = lay(type(supports, "", ""), width, at(length, 64, 0));
    var headed = lay(type(supports, heads, ""), width, at(length, 64, 0));

    assertNotEquals(Map.of(), head(headed));
    assertEquals(
        List.of(),
        plain.entrySet().stream()
            .filter(set -> !set.getValue().equals(headed.get(set.getKey())))
            .map(Map.Entry::getKey)
            .toList());
  }

  /// A step's outer block that a column or a cap of another support owns is held by that support,
  /// so neither check of what hangs takes it for a loose one.
  @Test
  void solvesWhereAnotherSupportHoldsTheEndOfAStep() {
    BridgeSite site =
        site(
            "{ name = near part = leg every = 6 cap = cap },"
                + " { name = far part = leg at = 3/7 side = both across = 2 wide = 3 long = 2 }",
            "{ support = far part = flare out = 1 }, { support = far part = neck out = 3 },"
                + " { support = far part = flare out = 3 }, { support = far part = neck }");
    site.bridge.put("width", 1L);
    site.bridge.put("path", List.of(at(0, 64, 0), at(14, 64, 0)));

    built(site);
  }

  @ParameterizedTest
  @CsvSource({"3", "7", "11"})
  void solvesASuspensionBridgeWithStepsOnItsTowersAndAnchorages(long width) {
    String library = TypeSources.library();
    int start = library.indexOf("bridge_type std_suspension {");
    String body =
        library
            .substring(start, library.indexOf("\n}\n", start))
            .replace("bridge_type std_suspension {", "bridge_type t {")
            .replace("{ part = anchorage at = 0 ", "{ name = west part = anchorage at = 0 ")
            .replace("{ part = anchorage at = 1 ", "{ name = east part = anchorage at = 1 ");
    var steps = new ArrayList<String>();
    for (String name : List.of("tower", "tower_end", "west", "east")) {
      for (int out = 2; out > 0; out--) {
        steps.add("{ support = " + name + " part = tower out = " + out + " }");
      }
    }
    BridgeSite site = site(ONE_PIER, "");
    retype(site, body + "\n  heads = [ " + String.join(", ", steps) + " ]\n}\n");
    site.bridge.put("width", width);
    site.bridge.put("path", List.of(at(0, 64, 0), at(25, 64, 0)));

    built(site);
  }

  /// The deck cuts the steps off before the edge of the site, so the bridge does not reach past it.
  @Test
  void countsNoStepThatTheDeckCutsInHowFarTheBridgeReaches() {
    var pier = "{ name = pier part = leg every = 12 side = both cap = cap footing = footing }";
    var steps = "{ support = pier part = leg out = 2 }, { support = pier part = leg out = 1 }";
    BridgeSite plain = site(pier, "");
    BridgeSite headed = site(pier, steps);
    for (BridgeSite site : List.of(plain, headed)) {
      var edge = new Box(at(-128, 0, -3), at(191, 127, 63));
      site.bridge.put("width", 5L);
      site.captured = site.bounds;
      site.bounds = edge;
      site.engine = forms -> EngineLowering.lower(edge, forms);
    }
    built(plain);
    var after = built(headed);
    assertEquals(
        List.of(),
        after.keySet().stream().filter(block -> block.z() < -3 || block.z() > 3).toList());
    // With room on both sides, so that the site does not cut the box that either declares.
    for (BridgeSite site : List.of(plain, headed)) {
      site.bounds = site.captured;
    }
    assertEquals(plain.design().declared(), headed.design().declared());
  }

  @ParameterizedTest
  @CsvSource({
    "nothing,nothing",
    "edge,'support is edge, which is not a support'",
  })
  void stopsAHeadThatNamesNoSupport(String support, String said) {
    var type =
        type(ONE_PIER, "{ support = " + support + " part = flare }", "")
            .replace("max_span = 96", "max_span = 96\n  guides = [ { name = edge side = both } ]");
    BridgeSite site = site(ONE_PIER, "");
    retype(site, type);

    var stop = site.stopped().summary();

    assertTrue(stop.contains(said), stop);
  }

  @Test
  void stopsMoreStepsThanASupportMayHave() {
    var steps =
        String.join(",", java.util.Collections.nCopies(65, "{ support = pier part = flare }"));
    BridgeSite site = site(ONE_PIER, steps);

    var stop = site.stopped().summary();

    assertTrue(stop.contains("support pier has more than 64 heads"), stop);
  }
}
