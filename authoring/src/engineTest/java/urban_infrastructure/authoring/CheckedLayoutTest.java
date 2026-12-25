package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.IntToLongFunction;
import java.util.function.LongBinaryOperator;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckReport;
import urban_infrastructure.authoring.check.CheckRequest;
import urban_infrastructure.authoring.check.CheckWorld;
import urban_infrastructure.authoring.check.StructureCheck;

/// The independent check on what the layout and the Engine's lowering give for built-in bridges, on
/// rock of several shapes. The deck of each line here is at height 100.
final class CheckedLayoutTest {
  private static final long BED = 40;

  /// Wide enough for the long line of the budget.
  private static final Box SITE =
      new Box(new Position(-512, -64, -512), new Position(2047, 319, 511));

  private static final Kit KIT = ShippedKitTest.shipped("plain_stone");

  private static final LongBinaryOperator LEVEL = (x, z) -> BED;

  /// Rock as far under the deck as the test site of the fixture has it.
  private static final LongBinaryOperator NEAR = (x, z) -> 96;

  /// The tag of a column of a support.
  private static final Pattern COLUMN = Pattern.compile("t(5(0[1-9]|[1-9][0-9])|600)x?");

  /// A layout over rock up to the height that `top` gives each column, with what it lowers to.
  private record Laid(StructureLine line, Set<Position> carried, Map<Position, LoweredCell> cells) {
    /// The blocks of the carried deck whose nearest station is one of the structure's.
    private Set<Position> stretch() {
      var first = HostLine.firstStations(line.stations(), 0, line.stations().size() - 1);
      var blocks = new HashSet<Position>();
      for (Position block : carried) {
        int station = HostLine.nearest(new Position(block.x(), 0, block.z()), first);
        if (station >= line.first() && station <= line.last()) {
          blocks.add(block);
        }
      }
      return blocks;
    }

    CheckReport check(LongBinaryOperator top, Map<Position, LoweredCell> set) {
      return StructureCheck.run(request(top, set));
    }

    CheckRequest request(LongBinaryOperator top, Map<Position, LoweredCell> set) {
      SnapshotWorld rock =
          snapshot(at -> at.y() <= top.applyAsLong(at.x(), at.z()) ? "stone" : "air");
      var world = new CheckWorld(rock, "minecraft:stone"::equals, "minecraft:stone"::equals, -64);
      return request(world, set);
    }

    CheckRequest request(CheckWorld world, Map<Position, LoweredCell> set) {
      return new CheckRequest(
          CheckKind.BRIDGE,
          new KeepOut(TestStructure.ARCH, List.of(), List.of()),
          set,
          Set.of(),
          SITE,
          world,
          List.of(),
          List.of(),
          Set.copyOf(line.stations().subList(line.first(), line.last() + 1)),
          carried,
          stretch(),
          Set.of(),
          Set.of(),
          Set.of());
    }

    CheckReport check(LongBinaryOperator top) {
      return check(top, cells);
    }
  }

  private static SnapshotWorld snapshot(Function<Position, String> block) {
    return (SnapshotWorld)
        Proxy.newProxyInstance(
            SnapshotWorld.class.getClassLoader(),
            new Class<?>[] {SnapshotWorld.class},
            (_, _, arguments) -> {
              var at = new Position((int) arguments[0], (int) arguments[1], (int) arguments[2]);
              return new BlockState("minecraft:" + block.apply(at), Map.of());
            });
  }

  private static TypeLayout layout(
      Map<String, Element> types, String type, StructureLine line, TypeDeck deck, Ground ground) {
    StructureType read = StructureType.read(TypeSite.problem(types), new Name(type), BRIDGE);
    return TypeLayout.lay(
        read,
        new TypeRequest(
            line, forms -> EngineLowering.lower(SITE, forms), KIT, ground, TypeSite.ROLES, deck));
  }

  private static Laid lay(String type, StructureLine line, TypeDeck deck, Ground ground) {
    return laid(layout(TypeLayoutTest.builtIn(), type, line, deck, ground), line, deck);
  }

  private static Laid laid(TypeLayout layout, StructureLine line, TypeDeck deck) {
    var lowered = assertInstanceOf(Lowered.class, EngineLowering.lower(SITE, layout.forms()));
    Set<Position> carried =
        deck instanceof TypeDeck.Carried host
            ? EngineSite.hostDeck(line, host.width(), host.deep())
            : Set.of();
    return new Laid(line, carried, lowered.cells());
  }

  private static Laid lay(String type, StructureLine line, long width, LongBinaryOperator top) {
    TypeDeck deck =
        width > 9 ? TypeDeck.carried(width, 1) : TypeDeck.section(new Name("deck_" + width));
    return lay(type, line, deck, ground(top));
  }

  /// Ground that bears at the height `top` gives each column.
  private static Ground ground(LongBinaryOperator top) {
    Ground level = Ground.level(BED);
    return new Ground() {
      @Override
      public OptionalLong bearing(long x, long z) {
        return OptionalLong.of(top.applyAsLong(x, z));
      }

      @Override
      public long surface(long x, long z) {
        return top.applyAsLong(x, z);
      }

      @Override
      public Stand stand(SupportPlace place) {
        return level.stand(place);
      }

      @Override
      public int abutment(boolean atStart) {
        return 1;
      }

      @Override
      public boolean fallsAway(long x, long z, long height) {
        return false;
      }
    };
  }

  /// The blocks of a line of a brace and of its joints.
  private static List<Position> blocks(BraceLine line) {
    var blocks = new ArrayList<>(line.blocks());
    blocks.addAll(line.jointBlocks());
    return blocks;
  }

  /// The fewest clear blocks between a surface block of the deck and a block of a line above it.
  private static long clearOverDeck(List<Position> line, Set<Position> deck) {
    return line.stream()
        .flatMapToLong(at ->
            deck.stream()
                .filter(top -> top.x() == at.x() && top.z() == at.z() && top.y() < at.y())
                .mapToLong(top -> at.y() - top.y() - 1))
        .min()
        .orElse(Long.MAX_VALUE);
  }

  private static Set<Position> surface(Laid laid) {
    var surface = new HashSet<Position>();
    laid.cells()
        .forEach((at, cell) -> {
          if (cell.part().filter(part -> part.role() == TypeSite.ROLES.surface()).isPresent()) {
            surface.add(at);
          }
        });
    assertFalse(surface.isEmpty());
    return surface;
  }

  /// Lays `std_arch` and a copy of it without `clear_over_deck`. What the arch lays has to be the
  /// copy's lines that leave 4 blocks clear or run under the deck, and both have to pass the check.
  ///
  /// @return how many beams from crown to crown the arch lays, and how many the copy
  private static List<Long> crownBeams(StructureLine line, long width) {
    TypeDeck deck =
        width > 9 ? TypeDeck.carried(width, 1) : TypeDeck.section(new Name("deck_" + width));
    String source = EngineSite.builtIn("std_arch").replace("clear_over_deck = 4", "");
    TypeLayout arch = layout(TypeLayoutTest.builtIn(), "std_arch", line, deck, ground(LEVEL));
    TypeLayout copy = layout(TypeText.read(source), "std_arch", line, deck, ground(LEVEL));
    // A host's deck is what it is, and the bridge's own is read from the cells it lowers to.
    Set<Position> surface =
        width > 9 ? EngineSite.hostDeck(line, width, 1) : surface(laid(arch, line, deck));

    // The records from the fourth on are the two that carry the beams from crown to crown.
    assertEquals(
        copy.braceLines().stream()
            .filter(beam -> beam.row() < 3 || clearOverDeck(blocks(beam), surface) >= 4)
            .map(CheckedLayoutTest::blocks)
            .toList(),
        arch.braceLines().stream().map(CheckedLayoutTest::blocks).toList());
    assertEquals(List.of(), failed(laid(arch, line, deck).check(LEVEL)));
    assertEquals(List.of(), failed(laid(copy, line, deck).check(LEVEL)));

    return Stream.of(arch, copy)
        .map(layout -> layout.braceLines().stream().filter(beam -> beam.row() >= 3).count())
        .toList();
  }

  @ParameterizedTest
  @CsvSource({
    "17, 0, 4",
    "24, 0, 4",
    "30, 0, 4",
    "31, 2, 4",
    "37, 2, 4",
    "38, 4, 4",
    "44, 4, 4",
    "49, 6, 6"
  })
  void aStraightArchLaysNoBeamThatHangsLowOverTheRoad(int stations, long beams, long all) {
    for (long width : new long[] {5, 9, 13}) {
      assertEquals(
          List.of(beams, all),
          crownBeams(EngineSite.straight(stations - 1, 0, 0), width),
          "width " + width);
    }
  }

  @Test
  void aClimbingArchAndABentOneLayNoBeamThatHangsLowOverTheRoad() {
    assertEquals(List.of(2L, 4L), crownBeams(EngineSite.straight(36, 4, 0), 5));
    assertEquals(List.of(2L, 4L), crownBeams(EngineSite.turn(8, 1), 5));
    // Climbing on a slant, with its own deck and with a host's.
    assertEquals(List.of(2L, 4L), crownBeams(EngineSite.straight(30, 8, 6), 9));
    assertEquals(List.of(2L, 4L), crownBeams(EngineSite.straight(28, 2, 5), 13));
  }

  /// On a slant that climbs, the lane of one edge of the deck stands a block over the lane in the
  /// middle where a beam passes it, and one column of blocks holds two stations of the deck.
  @Test
  void theDeckInAColumnIsAsHighAsItsHighestBlockInEveryLane() {
    assertEquals(List.of(0L, 4L), crownBeams(EngineSite.straight(15, 2, 10), 5));
    assertEquals(List.of(2L, 4L), crownBeams(EngineSite.straight(15, 2, 15), 9));
  }

  /// A road that climbs round and passes over itself, under the beams of an arch on its upper pass.
  @Test
  void aRoadThatPassesOverItselfIsAsHighThereAsItsUpperPass() {
    var corners =
        List.of(at(0, 100, 0), at(60, 100, 0), at(60, 106, 40), at(30, 106, 40), at(30, 106, -40));
    StructureLine upper = EngineSite.part(corners, List.of(0L, 0L, 0L, 0L, 0L), 155, 178);

    TypeDeck road = TypeDeck.carried(13, 1);
    String source = EngineSite.builtIn("std_arch").replace("clear_over_deck = 4", "");
    TypeLayout arch = layout(TypeLayoutTest.builtIn(), "std_arch", upper, road, ground(LEVEL));
    TypeLayout copy = layout(TypeText.read(source), "std_arch", upper, road, ground(LEVEL));

    assertEquals(4, copy.braceLines().stream().filter(beam -> beam.row() >= 3).count());
    assertEquals(0, arch.braceLines().stream().filter(beam -> beam.row() >= 3).count());
  }

  /// Beside rock that stands over the deck, on a slant and on one that climbs, a footing ends under
  /// the deck in every column of blocks that the deck has and no column of a leg does.
  @Test
  void noFootingReachesOverAColumnOfTheDeck() {
    LongBinaryOperator banks = (x, z) -> x < 12 || x > 36 ? 110 : BED;
    for (long rise : new long[] {0, 3, 8}) {
      for (long aside : new long[] {10, 20, 30}) {
        StructureLine line = EngineSite.straight(48, rise, aside);
        TypeDeck deck = TypeDeck.section(new Name("deck_9"));
        TypeLayout layout =
            layout(TypeLayoutTest.builtIn(), "std_suspension", line, deck, ground(banks));
        Laid laid = laid(layout, line, deck);
        var floors = new HashMap<Position, Long>();
        surface(laid)
            .forEach(at -> floors.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min));
        var legs = new HashSet<Position>();
        layout.members().supports().forEach(leg -> legs.addAll(columnsOf(leg.column())));

        var over =
            laid.cells().entrySet().stream()
                .filter(set -> COLUMN.matcher(set.getValue().part().orElseThrow().tag()).matches())
                .map(Map.Entry::getKey)
                .filter(at -> !legs.contains(new Position(at.x(), 0, at.z())))
                .filter(at -> {
                  Long floor = floors.get(new Position(at.x(), 0, at.z()));
                  return floor != null && at.y() >= floor;
                })
                .toList();

        assertEquals(List.of(), over, rise + " up and " + aside + " aside");
      }
    }
  }

  /// The member says nothing about a line that runs under the deck.
  @Test
  void aBeamUnderTheDeckIsLaidWhateverItsRecordAsksToLeaveClear() {
    String under = "to = under to_side = opposite every = 8";
    String source = EngineSite.builtIn("std_arch");
    String asking = source.replace(under, under + " clear_over_deck = 384");
    assertNotEquals(source, asking);
    StructureLine line = EngineSite.straight(48, 0, 0);
    TypeDeck deck = TypeDeck.section(new Name("deck_5"));
    Ground ground = ground(LEVEL);

    assertEquals(
        layout(TypeLayoutTest.builtIn(), "std_arch", line, deck, ground).braceLines().stream()
            .map(CheckedLayoutTest::blocks)
            .toList(),
        layout(TypeText.read(asking), "std_arch", line, deck, ground).braceLines().stream()
            .map(CheckedLayoutTest::blocks)
            .toList());
  }

  private static List<String> failed(CheckReport report) {
    return report.failures().stream().map(failure -> failure.row()).toList();
  }

  /// Rock in patches of 4 by 3 columns, most of it far below the deck and some up to it, with water
  /// standing in some of the low ones.
  private static SupportTerrain uneven(long seed) {
    return uneven(seed, -5, 5);
  }

  /// The same with patches as far to either side as a line that turns or slants goes.
  private static SupportTerrain uneven(long seed, long fromPatch, long toPatch) {
    var random = new Random(seed);
    var heights = new HashMap<Position, Long>();
    var flooded = new HashSet<Position>();
    for (long x = -2; x <= 17; x++) {
      for (long z = fromPatch; z <= toPatch; z++) {
        var patch = new Position(x, 0, z);
        boolean high = random.nextInt(2) == 0;
        heights.put(patch, high ? 95L + random.nextInt(5) : BED + random.nextInt(12));
        if (!high && random.nextInt(5) == 0) {
          flooded.add(patch);
        }
      }
    }
    LongBinaryOperator top =
        (x, z) ->
            heights.getOrDefault(new Position(Math.floorDiv(x, 4), 0, Math.floorDiv(z, 3)), BED);
    var ground = new SupportTerrain(top);
    ground.soil = 0;
    for (Position patch : flooded) {
      ground.fill(
          patch.x() * 4,
          patch.x() * 4 + 3,
          heights.get(patch) + 1,
          80,
          patch.z() * 3,
          patch.z() * 3 + 2,
          "water");
    }
    return ground;
  }

  /// Takes the rock out from under the top two blocks of some high patches, so that they are a
  /// crust over a hollow, which does not bear.
  private static SupportTerrain hollowed(SupportTerrain ground, long seed) {
    var random = new Random(seed);
    for (long x = -2; x <= 17; x++) {
      for (long z = -5; z <= 5; z++) {
        long top = ground.bearingAt(x * 4, z * 3);
        if (top > BED + 12 && random.nextInt(4) == 0) {
          ground.fill(x * 4, x * 4 + 3, BED + 12, top - 2, z * 3, z * 3 + 2, "air");
        }
      }
    }
    return ground;
  }

  /// Where the library gives a layout, the independent check finds nothing wrong with it. The same
  /// bents laid where the type wants them, on the highest rock of each column, fail the check over
  /// some of the same ground.
  @Test
  void whatTheSupportsLibraryAllowsPassesTheCheck() {
    StructureLine line = EngineSite.straight(60, 0, 0);
    TypeDeck deck = TypeDeck.section(new Name("deck_9"));
    long soffit =
        lay("std_bents", line, deck, Ground.level(BED)).cells().keySet().stream()
            .filter(at -> at.x() == line.stations().get(30).x() && at.z() == 0)
            .mapToLong(Position::y)
            .min()
            .orElseThrow();

    int placed = 0;
    int naive = 0;
    for (long seed = 0; seed < 300; seed++) {
      SupportTerrain ground = hollowed(uneven(seed), seed);
      var rock =
          new CheckWorld(
              snapshot(at -> ground.block(at).orElseThrow().block().substring(10)),
              block -> block.equals("minecraft:stone") || block.equals("minecraft:water"),
              "minecraft:stone"::equals,
              -64);
      var ask = new SupportAsk(line, soffit, 9, ground);
      ask.rows.add(ask.bent(9, new Supports.Every(12, 6)));
      ask.inWater = true;
      var question = ask.question();
      if (!(Supports.place(question) instanceof Supports.Answer.Placed answer)) {
        continue;
      }
      placed++;

      Laid laid = lay("std_bents", line, deck, Supports.ground(question, answer));
      assertEquals(
          List.of(), failed(StructureCheck.run(laid.request(rock, laid.cells()))), "seed " + seed);

      Laid wanted = lay("std_bents", line, deck, ground((x, z) -> ground.bearingAt(x, z)));
      if (!failed(StructureCheck.run(wanted.request(rock, wanted.cells()))).isEmpty()) {
        naive++;
      }
    }

    assertTrue(placed >= 50, placed + " layouts");
    assertTrue(naive > 0, "the ground never troubles a bent laid where it is wanted");
  }

  /// A slanted, a curved and a climbing line, on each of which one station covers several blocks of
  /// an offset.
  @Test
  void whatTheSupportsLibraryAllowsPassesTheCheckOffTheAxis() {
    var lines =
        List.of(
            EngineSite.straight(52, 0, 21), EngineSite.turn(20, 1), EngineSite.straight(52, 6, 21));
    TypeDeck deck = TypeDeck.section(new Name("deck_9"));
    // The lowest block of this deck, over the surface of its station.
    long under =
        lay("std_bents", EngineSite.straight(60, 0, 0), deck, Ground.level(BED))
                .cells()
                .keySet()
                .stream()
                .filter(at -> at.x() == 30 && at.z() == 0)
                .mapToLong(Position::y)
                .min()
                .orElseThrow()
            - 100;

    for (StructureLine line : lines) {
      var walk = Supports.walked(line, TypeSite.engine(), TypeSite.ROLES);
      assertTrue(
          IntStream.rangeClosed(line.first(), line.last())
              .anyMatch(k -> walk.stretch(3, k).size() > 1),
          line.corners() + " has one block to a station");
      int placed = 0;
      for (long seed = 0; seed < 100; seed++) {
        SupportTerrain ground = uneven(seed, -12, 14);
        var ask = climbing(line, under, ground);
        var question = ask.question();
        if (!(Supports.place(question) instanceof Supports.Answer.Placed answer)) {
          continue;
        }
        placed++;

        Laid laid = lay("std_bents", line, deck, Supports.ground(question, answer));
        var rock =
            new CheckWorld(
                snapshot(at -> ground.block(at).orElseThrow().block().substring(10)),
                block -> block.equals("minecraft:stone") || block.equals("minecraft:water"),
                "minecraft:stone"::equals,
                -64);
        assertEquals(
            List.of(),
            failed(StructureCheck.run(laid.request(rock, laid.cells()))),
            line.corners() + " seed " + seed);
      }
      assertTrue(placed >= 10, line.corners() + " " + placed + " layouts");
    }
  }

  /// Bents under a `deck_9` whose lowest block is `under` from the surface of each station, along a
  /// line that may climb.
  private static SupportAsk climbing(StructureLine line, long under, SupportTerrain ground) {
    var ask = new SupportAsk(line, 100 + under, 9, ground);
    ask.inWater = true;
    IntToLongFunction soffit = station -> line.stations().get(station).y() + under;
    var walk = Supports.walked(line, TypeSite.engine(), TypeSite.ROLES);
    ask.lowest.clear();
    ask.highest.clear();
    for (long across = -4; across <= 4; across++) {
      for (int k = line.first(); k <= line.last(); k++) {
        for (Position at : walk.stretch(across, k)) {
          var column = new Position(at.x(), 0, at.z());
          ask.lowest.merge(column, soffit.applyAsLong(k), Math::min);
          ask.highest.merge(column, soffit.applyAsLong(k), Math::max);
        }
      }
    }
    ask.rows.add(
        new Supports.Row(
            List.of(new Supports.Across(-4, -3), new Supports.Across(3, 4)),
            1,
            1,
            2,
            new Supports.Every(12, 6),
            station -> soffit.applyAsLong(station) - 3,
            Optional.of(
                new Supports.Cap(
                    new Supports.Across(-4, 4), 2, station -> soffit.applyAsLong(station) - 1))));
    return ask;
  }

  @Test
  void theBridgesOnPiersAndTheBeamPassOnAStraightLine() {
    Map<String, Long> lengths = Map.of("std_piers", 60L, "std_bents", 60L, "std_beam", 16L);

    lengths.forEach((type, length) -> {
      Laid laid = lay(type, EngineSite.straight(length, 0, 0), 5, LEVEL);

      assertEquals(List.of(), failed(laid.check(LEVEL)), type);
    });
  }

  /// On a curve and on a slant the two stations of a bent's cap fall into pieces that touch no leg
  /// at the cap's height. The deck's beam above holds them.
  @Test
  void bentsOnCurvesAndSlantsPassAtEveryWidth() {
    var lines =
        List.of(
            EngineSite.line(
                List.of(
                    new Position(6, 100, 12), new Position(16, 100, 24), new Position(23, 100, 11)),
                List.of(0L, 7L, 0L)),
            EngineSite.turn(12, 1),
            EngineSite.straight(48, 0, 13),
            EngineSite.straight(40, 0, 40),
            EngineSite.straight(9, 0, 44));
    for (StructureLine line : lines) {
      for (long width = 5; width <= 15; width += 2) {
        Laid laid = lay("std_bents", line, width, LEVEL);

        assertEquals(List.of(), failed(laid.check(LEVEL)), line.corners() + " " + width);
      }
    }
  }

  /// A tower at the end of a stretch of a road passes blocks of the road's deck beyond the stretch.
  /// The layout leaves them to the road, and the tower stands on through them.
  @Test
  void aBridgeOnAStretchOfARoadPassesBesideTheDeckBeyondIt() {
    Laid laid =
        suspended(
            List.of(new Position(3, 100, 16), new Position(15, 100, 6), new Position(21, 100, 17)),
            7,
            7,
            19);

    assertEquals(List.of(), failed(laid.check(NEAR)));
  }

  /// A wrong solver: its tower takes a block of the road beyond the structure's stretch.
  @Test
  void aTowerThatTakesABlockOfTheRoadBeyondTheStretchIsCaught() {
    Laid laid =
        suspended(
            List.of(new Position(0, 100, 0), new Position(26, 100, 0), new Position(65, 100, 12)),
            13,
            2,
            36);
    assertEquals(List.of(), failed(laid.check(NEAR)));
    var road = new Position(34, 100, 5);
    assertFalse(laid.cells().containsKey(road));
    assertTrue(laid.carried().contains(road));

    var wrong = new HashMap<>(laid.cells());
    wrong.put(road, laid.cells().get(new Position(34, 99, 5)));
    CheckReport report = laid.check(NEAR, wrong);

    assertEquals(List.of("cells_allowed"), failed(report));
    assertEquals(List.of(road), report.failures().getFirst().cells());
  }

  /// A `std_suspension` on a stretch of a road 5 wide with one corner, over rock close under it.
  private static Laid suspended(List<Position> corners, long radius, int first, int last) {
    StructureLine line = EngineSite.part(corners, List.of(0L, radius, 0L), first, last);
    return lay("std_suspension", line, TypeDeck.carried(5, 1), ground(NEAR));
  }

  /// Rock rims at the deck or one below it stand right under the deck, so the abutments have no
  /// cell to lay.
  @Test
  void bridgesBetweenRockRimsPass() {
    var lengths = Map.of("std_beam", 14L, "std_arch", 48L, "std_piers", 23L);
    lengths.forEach((type, length) -> {
      for (long rim : new long[] {100, 99}) {
        LongBinaryOperator gorge = (x, z) -> x <= 2 || x >= length - 2 ? rim : BED;
        Laid laid = lay(type, EngineSite.straight(length, 0, 0), 5, gorge);

        assertEquals(List.of(), failed(laid.check(gorge)), type + " " + rim);
      }
    });
  }

  /// A wrong solver: it does not fill a foot down to the lower columns under it, on rock that falls
  /// across the line.
  @Test
  void aFootThatIsNotFilledToItsLowerColumnsIsCaught() {
    for (String type : List.of("std_piers", "std_bents", "std_suspension", "std_arch")) {
      for (long fall = 1; fall <= 3; fall++) {
        long steep = fall;
        LongBinaryOperator slope = (x, z) -> 70 + Math.floorDiv(-steep * z, 4);
        Laid laid = lay(type, EngineSite.straight(64, 0, 0), 9, slope);
        assertEquals(List.of(), failed(laid.check(slope)), type + " " + fall);

        var wrong = new HashMap<>(laid.cells());
        var hanging = new TreeSet<Position>();
        cutFeet(wrong, slope, hanging);
        CheckReport report = laid.check(slope, wrong);

        assertFalse(hanging.isEmpty(), type + " " + fall);
        assertEquals(List.of("supports_reach_bearing"), failed(report), type + " " + fall);
        // Every column that hangs is named, and no other. Where a cable crosses a tower, the
        // column above it is named too.
        List<Position> named = report.failures().getFirst().cells();
        assertTrue(named.containsAll(hanging), type + " " + fall);
        assertEquals(columnsOf(hanging), columnsOf(named), type + " " + fall);
      }
    }
  }

  private static Set<Position> columnsOf(Collection<Position> cells) {
    var columns = new HashSet<Position>();
    cells.forEach(at -> columns.add(new Position(at.x(), 0, at.z())));
    return columns;
  }

  /// Takes out of each foot the cells that are not above the highest rock under it, and gives the
  /// lowest cell that is left of each column that then stands on nothing.
  private static void cutFeet(
      Map<Position, LoweredCell> cells, LongBinaryOperator top, Set<Position> hanging) {
    var columns = new HashSet<Position>();
    cells.forEach((at, cell) -> {
      if (COLUMN.matcher(cell.part().orElseThrow().tag()).matches()) {
        columns.add(at);
      }
    });
    var seen = new HashSet<Position>();
    for (Position start : columns) {
      Position first = new Position(start.x(), 0, start.z());
      if (seen.contains(first)) {
        continue;
      }
      var foot = foot(first, columns);
      seen.addAll(foot);
      long highest =
          foot.stream().mapToLong(at -> top.applyAsLong(at.x(), at.z())).max().orElseThrow();
      columns.stream()
          .filter(at -> foot.contains(new Position(at.x(), 0, at.z())))
          .forEach(at -> {
            if (at.y() <= highest) {
              cells.remove(at);
            } else if (at.y() == highest + 1 && top.applyAsLong(at.x(), at.z()) < highest) {
              hanging.add(at);
            }
          });
    }
  }

  /// The columns of the plan that touch a side of one another, from one of them.
  private static Set<Position> foot(Position first, Set<Position> columns) {
    var plan = new HashSet<Position>();
    columns.forEach(at -> plan.add(new Position(at.x(), 0, at.z())));
    var foot = new HashSet<Position>(List.of(first));
    var next = new ArrayDeque<>(List.of(first));
    while (!next.isEmpty()) {
      for (Position side : EngineSite.beside(next.remove())) {
        if (plan.contains(side) && foot.add(side)) {
          next.add(side);
        }
      }
    }
    return foot;
  }

  /// The check runs on every solve, so it has a budget, held here on as long a line as any test
  /// lays.
  @Test
  void aBridgeOfTwelveHundredStationsIsCheckedWithinASecond() {
    Laid laid = lay("std_piers", EngineSite.straight(1199, 0, 0), 5, LEVEL);
    CheckRequest request = laid.request(LEVEL, laid.cells());

    CheckReport report = assertTimeout(Duration.ofSeconds(1), () -> StructureCheck.run(request));

    assertEquals(List.of(), failed(report));
  }

  /// A wrong solver: it takes the rock under one pier for a block higher than it is, so that pier
  /// stands a block short.
  @Test
  void aSupportShortenedByABlockIsCaught() {
    StructureLine line = EngineSite.straight(60, 0, 0);
    var pier = new ArrayList<Position>();
    for (Position cell : lay("std_piers", line, 5, LEVEL).cells().keySet()) {
      if (cell.y() == BED + 1 && cell.x() > 5 && cell.x() < 30) {
        pier.add(cell);
      }
    }
    LongBinaryOperator wrong =
        (x, z) -> pier.stream().anyMatch(at -> at.x() == x && at.z() == z) ? BED + 1 : BED;

    CheckReport report = lay("std_piers", line, 5, wrong).check(LEVEL);

    assertEquals(List.of("supports_reach_bearing"), failed(report));
    assertEquals(
        pier.stream().map(at -> new Position(at.x(), at.y() + 1, at.z())).sorted().toList(),
        report.failures().getFirst().cells());
  }
}
