package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.ToLongFunction;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import urban_infrastructure.Solved;

/// Bridges whose type has an `underside`, over the Engine's own lowering, each held against the
/// same bridge of the type without one.
final class UndersideTest {
  private static final String BELLY = "test:belly";
  private static final long[][] SIDES = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};

  /// Every part that stands under a deck or hangs from its soffit, so that a clash would show.
  private static final String UNDER_DECK =
      """
      bridge_type lined {
        max_span = 96
        guides = [
          { name = edge side = both },
          { name = under side = both across = 1 base = soffit up = -1 }
        ]
        supports = [ { part = leg every = 12 side = both cap = cap cap_deep = 2 footing = footing } ]
        slots = [
          { name = parapet follows = edge up = 1 },
          { name = lamps follows = under }
        ]
      }
      """;

  /// A slot on a guide over the deck, and one on a guide under its soffit.
  private static final String WITH_PLACES =
      """
      bridge_type lined {
        max_span = 96
        guides = [
          { name = edge side = both part = frame },
          { name = hang base = soffit up = -1 part = frame }
        ]
        supports = [ { part = leg every = 12 side = both } ]
        slots = [
          { name = parapet follows = edge up = 1 },
          { name = lamps follows = hang every = 8 }
        ]
      }
      """;

  /// A line, the width of the deck on it, and whether a road has that deck.
  private record Deck(
      String name, List<Position> corners, List<Long> radii, long width, boolean carried) {
    @Override
    public String toString() {
      return (carried ? "carried " : "own ") + name + " " + width + " wide";
    }
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  static Stream<Arguments> decks() {
    var straight = List.of(at(0, 64, 0), at(40, 64, 0));
    var bent = List.of(at(0, 64, 0), at(24, 64, 0), at(24, 64, 24));
    var slanted = List.of(at(0, 64, 0), at(36, 64, 17));
    var climbing = List.of(at(0, 64, 0), at(40, 68, 0));
    var climbingBend = List.of(at(0, 64, 0), at(24, 67, 0), at(24, 70, 24));
    var cases = new ArrayList<Arguments>();
    for (boolean carried : new boolean[] {false, true}) {
      var decks =
          new ArrayList<Deck>(
              List.of(
                  new Deck("straight", straight, List.of(), 3, carried),
                  new Deck("straight", straight, List.of(), 9, carried),
                  new Deck("bent", bent, List.of(8L), 5, carried),
                  new Deck("sharp", bent, List.of(0L), 5, carried),
                  new Deck("slanted", slanted, List.of(), 5, carried),
                  new Deck("climbing", climbing, List.of(), 5, carried),
                  new Deck("climbing bend", climbingBend, List.of(8L), 7, carried)));
      for (Deck deck : decks) {
        for (long deep : new long[] {1, 3}) {
          cases.add(Arguments.of(deck, deep));
        }
      }
    }
    return cases.stream();
  }

  @ParameterizedTest
  @MethodSource("decks")
  void coversEveryColumnOfTheDeckAndNothingElse(Deck deck, long deep) {
    BridgeSite plain = site(deck, UNDER_DECK);
    BridgeSite lined = site(deck, underside(UNDER_DECK, deep));

    Map<Position, String> without = built(plain);
    Map<Position, String> with = built(lined);

    Map<Position, Long> lowest = lowest(deck, plain, without);
    // The host's deck is read, so its steps are filled column by column. A deck of its own steps
    // from station to station, and what is under it steps with it, so it may stop a block short.
    assertEquals(List.of(), faults(with, lowest, deep, _ -> Long.MIN_VALUE, deck.carried()));
    assertEquals(List.of(), bare(with, lowest));
    // The deck itself and what stands on it are as they were.
    assertEquals(over(without, lowest), over(with, lowest));
  }

  static Stream<Arguments> straightDecks() {
    return decks().filter(one -> ((Deck) one.get()[0]).name().equals("straight"));
  }

  @ParameterizedTest
  @MethodSource("straightDecks")
  void movesWhatStandsUnderALevelStraightDeckDownWithIt(Deck deck, long deep) {
    Map<Position, String> without = built(site(deck, UNDER_DECK));
    Map<Position, String> with = built(site(deck, underside(UNDER_DECK, deep)));

    var moved = new HashMap<Position, Long>();
    without.forEach((cell, block) -> {
      if (cell.y() < 64 && !block.equals("test:deck") && !block.equals("test:footing")) {
        moved.merge(at(cell.x(), 0, cell.z()), cell.y() - deep, Math::max);
      }
    });
    var stand = new HashMap<Position, Long>();
    with.forEach((cell, block) -> {
      if (cell.y() < 64 && !block.matches("test:(deck|footing|belly)")) {
        stand.merge(at(cell.x(), 0, cell.z()), cell.y(), Math::max);
      }
    });
    assertEquals(moved, stand);
  }

  @ParameterizedTest
  @MethodSource("types")
  void coversTheDeckOfEveryKindOfBridge(String type, long length, long deep) {
    var line = List.of(at(0, 64, 0), at(length, 64, 0));
    var deck = new Deck(type, line, List.of(), 5, false);
    BridgeSite plain = overValley(site(deck, renamed(type)), length, deep);
    BridgeSite lined = overValley(site(deck, underside(renamed(type), deep)), length, deep);

    Map<Position, String> without = built(plain);
    Map<Position, String> with = built(lined);

    Map<Position, Long> lowest = lowest(deck, plain, without);
    assertEquals(
        List.of(),
        faults(
            with, lowest, deep, column -> plain.ground.applyAsLong(column.x(), column.z()), false));
    assertEquals(over(without, lowest), over(with, lowest));
  }

  static Stream<Arguments> types() {
    return Stream.of(
            "std_piers 40",
            "std_bents 40",
            "std_beam 14",
            "std_arch 60",
            "std_truss 48",
            "std_suspension 80",
            "cable_stayed_fan 64",
            "covered_bridge 24")
        .flatMap(row -> {
          String[] words = row.split(" ");
          return Stream.of(1L, 3L)
              .map(deep -> Arguments.of(words[0], Long.parseLong(words[1]), deep));
        });
  }

  @ParameterizedTest
  @MethodSource("lifecycles")
  void changesOnlyWhatIsUnderTheDeckOfABuiltBridgeAndGivesItBack(boolean carried) {
    var line = List.of(at(0, 64, 0), at(40, 64, 0));
    var deck = new Deck("straight", line, List.of(), 5, carried);
    BridgeSite site = site(deck, UNDER_DECK);
    Map<Position, String> plain = built(site);

    retype(site, underside(UNDER_DECK, 3));
    Map<Position, String> lined = built(site);

    assertEquals(built(site(deck, underside(UNDER_DECK, 3))), lined);
    var changed = new HashSet<>(plain.entrySet());
    changed.addAll(lined.entrySet());
    changed.removeIf(cell -> plain.entrySet().contains(cell) && lined.entrySet().contains(cell));
    assertNotEquals(Set.of(), changed);
    assertEquals(List.of(), changed.stream().filter(cell -> cell.getKey().y() >= 64).toList());
    assertEquals(lined, built(site));

    retype(site, UNDER_DECK);
    assertEquals(plain, built(site));

    retype(site, underside(UNDER_DECK, 3));
    built(site);
    site.bridge.put("remove", 1);
    assertEquals(Map.of(), built(site));
  }

  static Stream<Boolean> lifecycles() {
    return Stream.of(false, true);
  }

  @Test
  void leavesAGapInTheDeckOpenBelow() {
    var line = List.of(at(0, 64, 0), at(40, 64, 0));
    var deck = new Deck("gapped", line, List.of(), 5, false);
    BridgeSite site = site(deck, underside(UNDER_DECK, 2));
    site.bridge.put("gaps", List.of(Map.of("from", 17L, "to", 20L)));

    Map<Position, String> with = built(site);

    var open =
        with.keySet().stream().filter(cell -> cell.x() >= 17 && cell.x() <= 20 && cell.y() > 40);
    assertEquals(
        List.of(), open.filter(cell -> Math.abs(cell.z()) <= 2 && cell.y() <= 64).toList());
    assertEquals(BELLY, with.get(at(16, 62, 0)));
    assertEquals(BELLY, with.get(at(21, 62, 0)));
  }

  @ParameterizedTest
  @MethodSource("lifecycles")
  void setsNothingWhereRockStandsInItsPlace(boolean carried) {
    var line = List.of(at(0, 64, 0), at(40, 64, 0));
    var deck = new Deck("rock", line, List.of(), 5, carried);
    BridgeSite plain = site(deck, UNDER_DECK);
    BridgeSite lined = site(deck, underside(UNDER_DECK, 3));
    // A knob that reaches the second layer of the underside, between two supports.
    for (BridgeSite site : List.of(plain, lined)) {
      site.ground = (x, _) -> x >= 16 && x <= 20 ? 62 : 40;
    }

    Map<Position, String> without = built(plain);
    Map<Position, String> with = built(lined);

    Map<Position, Long> lowest = lowest(deck, plain, without);
    assertEquals(
        List.of(),
        faults(with, lowest, 3, column -> column.x() >= 16 && column.x() <= 20 ? 62 : 40, false));
  }

  private static BridgeSite site(Deck deck, String type) {
    BridgeSite site = BridgeSite.straight("lined", 40);
    site.types = TypeSources.library() + "\n" + type;
    site.typeSaved = type;
    site.bounds = new Box(new Position(-128, 0, -128), new Position(191, 127, 191));
    site.engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
    Map<String, Object> drawn = deck.carried() ? site.road : site.bridge;
    if (deck.carried()) {
      site.bridge.remove("path");
      site.bridge.remove("width");
      site.bridge.put("carries", "road");
    }
    drawn.put(deck.carried() ? "line" : "path", deck.corners());
    drawn.put("radius", deck.radii());
    drawn.put("width", deck.width());
    if (deck.corners().stream().anyMatch(corner -> corner.y() != 64)) {
      site.bridge.put("max_grade", new Rational(1, 5));
    }
    return site;
  }

  /// Banks at both ends that leave room for the underside under the deck, and a floor between them.
  private static BridgeSite overValley(BridgeSite site, long length, long deep) {
    site.ground = (x, _) -> x <= 0 || x >= length ? 63 - deep : 40;
    return site;
  }

  private static void retype(BridgeSite site, String type) {
    site.types = TypeSources.library() + "\n" + type;
    site.typeSaved = type;
  }

  private static String underside(String type, long deep) {
    int end = type.lastIndexOf('}');
    return type.substring(0, end) + "  underside = belly\n  underside_deep = " + deep + "\n}\n";
  }

  /// A built-in type, or one of the fixture's, under the name the sites here use.
  private static String renamed(String name) {
    var found = Pattern.compile("(?ms)^bridge_type " + name + " .*?^}").matcher(TypeSources.all());
    if (!found.find()) {
      throw new AssertionError("no built-in type " + name);
    }
    return found.group().replaceFirst(name, "lined") + "\n";
  }

  @ParameterizedTest
  @CsvSource({"clear_over_road,false", "clear_over_water,false", "clear_over_water,true"})
  void countsTheUndersideInTheClearHeightOverWhatPassesBelow(String setting, boolean carried) {
    var line = List.of(at(0, 64, 0), at(40, 64, 0));
    var deck = new Deck("straight", line, List.of(), 5, carried);
    BridgeSite plain = site(deck, UNDER_DECK);
    BridgeSite lined = site(deck, underside(UNDER_DECK, 3));
    for (BridgeSite site : List.of(plain, lined)) {
      site.settings.put(setting, 6L);
      passUnder(setting, site);
    }

    assertInstanceOf(Supports.Answer.Placed.class, plain.trial().answer());
    plain.solved();
    var refused = assertInstanceOf(Supports.Answer.Refused.class, lined.trial().answer());
    assertEquals("clearance", refused.rejections().getFirst().reason());
    String said = lined.stopped().summary();
    assertTrue(said.contains("leaves 5 blocks clear over "), said);

    lined.settings.put(setting, 3L);
    assertInstanceOf(Supports.Answer.Placed.class, lined.trial().answer());
    lined.solved();
  }

  /// A station of a slanted deck can stand in two columns, and rock under one of them leaves the
  /// other open unless the underside is set there.
  @Test
  void coversAColumnWhoseNeighborAlongTheStationStandsOnRock() {
    var line = List.of(at(0, 64, 0), at(36, 64, 17));
    BridgeSite site =
        site(new Deck("slanted", line, List.of(), 5, false), underside(UNDER_DECK, 3));
    site.ground = (x, z) -> Math.floorMod(x + z, 2) == 0 ? 62 : 40;

    Map<Position, String> with = built(site);

    var open = new ArrayList<Position>();
    with.forEach((cell, block) -> {
      if (block.equals("test:deck") && site.ground.applyAsLong(cell.x(), cell.z()) == 40) {
        for (long y = 61; y <= 63; y++) {
          if (!with.containsKey(at(cell.x(), y, cell.z()))) {
            open.add(at(cell.x(), y, cell.z()));
          }
        }
      }
    });
    assertEquals(List.of(), open.stream().limit(20).toList());
  }

  /// Where a road climbs round and crosses over itself, a column has a deck on each pass, and each
  /// of the two is covered.
  @Test
  void coversBothDecksOfARoadThatPassesOverItself() {
    var corners =
        List.of(at(0, 64, 0), at(40, 64, 0), at(40, 68, 20), at(20, 68, 20), at(20, 68, -20));
    var deck = new Deck("crossing", corners, List.of(0L, 0L, 0L), 5, true);
    BridgeSite site = site(deck, underside(UNDER_DECK, 1));
    // The two passes are side by side at the edge of the crossing, which reads as one step.
    site.bridge.put("max_step", 4L);

    Map<Position, String> with = built(site);

    var surface = CarriedDeck.whole(StructureLine.read(site.problem()), deck.width());
    assertEquals(
        List.of(),
        surface.stream()
            .filter(top -> !with.containsKey(at(top.x(), top.y() - 1, top.z())))
            .limit(20)
            .toList());
  }

  /// A road or water whose top is at 55, under the middle of a span.
  private static void passUnder(String setting, BridgeSite site) {
    if (setting.equals("clear_over_road")) {
      site.road.put("line", List.of(at(18, 55, -30), at(18, 55, 30)));
      site.road.put("width", 3L);
      site.bridge.put("crosses", List.of("road"));
      site.roadFiles.put("solved", BridgeSite.emptyRoadway("road"));
      return;
    }
    for (long x = 16; x <= 20; x++) {
      for (long z = -8; z <= 8; z++) {
        for (long y = 41; y <= 55; y++) {
          site.blocks.put(at(x, y, z), "minecraft:water");
        }
      }
    }
  }

  /// The underside of a carried deck is part of what has to be held, and holds none of it.
  @Test
  void stopsWhereNothingHoldsACarriedDeckAndItsUnderside() {
    var line = List.of(at(0, 64, 0), at(40, 64, 0));
    var deck = new Deck("straight", line, List.of(), 5, true);
    BridgeSite site =
        site(deck, "bridge_type lined { max_span = 96 abutments = none underside = belly }");
    site.ground = (_, _) -> 40;

    String said = site.stopped().summary();

    assertTrue(said.contains("would hang free"), said);
  }

  /// An end beside the deck that counts from the soffit moves down with it, and the underside
  /// covers no column there, so what held the end is out of its reach until it is raised by as
  /// much.
  @Test
  void stopsABraceThatEndsBesideTheDeckUntilItsEndIsRaised() {
    var line = List.of(at(0, 64, 0), at(40, 64, 0));
    var deck = new Deck("straight", line, List.of(), 5, true);
    String type =
        """
        bridge_type lined {
          max_span = 96
          abutments = none
          guides = [
            { name = edge side = both },
            { name = low side = both across = 1 base = soffit up = -4 part = beam },
            { name = under side = both across = 1 base = soffit up = -1 }
          ]
          supports = [ { part = leg every = 8 } ]
          braces = [ { brace = post from = low to = under every = 4 } ]
          slots = [ { name = parapet follows = edge up = 1 } ]
        }
        """;
    built(site(deck, type));
    BridgeSite lined = site(deck, underside(type, 1));

    String said = lined.stopped().summary();

    assertTrue(said.contains("braces_reach_both_ends"), said);
    built(site(deck, underside(type.replace("to = under ", "to = under to_up = 1 "), 1)));
  }

  @ParameterizedTest
  @MethodSource("lifecycles")
  void movesAPlaceDownOnlyWhereItsGuideStandsAtTheSoffit(boolean carried) {
    var line = List.of(at(0, 64, 0), at(40, 64, 0));
    var deck = new Deck("straight", line, List.of(), 5, carried);
    BridgeSite plain = site(deck, WITH_PLACES);
    BridgeSite lined = site(deck, underside(WITH_PLACES, 3));

    Solved without = plain.accept(plain.solved());
    Solved with = lined.accept(lined.solved());

    assertEquals(places(without, "parapet", 0), places(with, "parapet", 0));
    assertEquals(places(without, "lamps", 3), places(with, "lamps", 0));
  }

  /// Where the places of a slot are, each `down` blocks lower.
  private static List<Position> places(Solved solved, String slot, long down) {
    var line = Objects.requireNonNull(solved.line());
    var places = new ArrayList<Position>();
    for (int i = 0; i < line.slots().size(); i++) {
      if (line.slots().get(i).name().toString().contains(slot)) {
        for (var place : line.points(i)) {
          places.add(at(place.at().x(), place.at().y() - down, place.at().z()));
        }
      }
    }
    assertNotEquals(List.of(), places);
    return places;
  }

  @ParameterizedTest
  @MethodSource("lifecycles")
  void closesTopSlabsOfTheUndersideOnlyDirectlyOverASupport(boolean carried) {
    var line = List.of(at(0, 64, 0), at(40, 64, 0));
    var deck = new Deck("straight", line, List.of(), 5, carried);
    BridgeSite site = site(deck, underside(UNDER_DECK, 1));
    site.defaults.put(BELLY, Map.of("type", "top"));

    Map<Position, String> with = built(site);

    var types = new TreeSet<String>();
    with.forEach((cell, block) -> {
      if (block.equals(BELLY)) {
        String below = with.getOrDefault(at(cell.x(), cell.y() - 1, cell.z()), "");
        String type = site.now(cell).properties().get("type");
        assertEquals(below.matches("test:(leg|cap)") ? "double" : "top", type, cell.toString());
        types.add(type);
      }
    });
    assertEquals(Set.of("double", "top"), types);
  }

  @Test
  void leavesTheCellsOfTheBridgeBesideIt() {
    var first = List.of(at(0, 64, 0), at(40, 64, 0));
    var second = List.of(at(0, 64, 5), at(40, 64, 5));
    BridgeSite one = site(new Deck("first", first, List.of(), 5, false), underside(UNDER_DECK, 1));
    BridgeSite two =
        site(new Deck("second", second, List.of(), 5, false), underside(UNDER_DECK, 3));
    Solution solution = one.solved();
    two.peers.put("lane", two.lane);
    two.laneFiles.put("solved", solution.data());
    two.bridge.put("beside", List.of("lane"));

    Map<Position, String> standing = built(one);
    Map<Position, String> laid = built(two);

    assertEquals(List.of(), laid.keySet().stream().filter(standing::containsKey).toList());
    var open = new ArrayList<Position>();
    for (long x = 1; x < 40; x++) {
      for (long z = 3; z <= 7; z++) {
        for (long y = 61; y <= 63; y++) {
          if (!laid.containsKey(at(x, y, z)) && !standing.containsKey(at(x, y, z))) {
            open.add(at(x, y, z));
          }
        }
      }
    }
    assertEquals(List.of(), open.stream().limit(20).toList());
  }

  /// A carried deck of two bridges that meet after station 24, on lines that turn by up to 20.
  @Test
  void leavesTheColumnsOfTheBridgeThatItJoins() {
    for (long turn = 0; turn <= 20; turn++) {
      List<Position> corners = List.of(at(0, 64, 0), at(50, 64, turn));
      var deck = new Deck("joined", corners, List.of(), 5, true);

      Set<Position> lower = joinedBelly(deck, true);
      Set<Position> upper = joinedBelly(deck, false);

      var twice = new HashSet<>(lower);
      twice.retainAll(upper);
      assertEquals(Set.of(), twice, "turn " + turn);
      var covered = new HashSet<Position>();
      lower.forEach(cell -> covered.add(at(cell.x(), 0, cell.z())));
      upper.forEach(cell -> covered.add(at(cell.x(), 0, cell.z())));
      BridgeSite site = site(deck, UNDER_DECK);
      assertEquals(lowest(deck, site, Map.of()).keySet(), covered, "turn " + turn);
    }
  }

  /// The underside of the bridge up to station 24 of the road when `lower`, and else from 25 on.
  private static Set<Position> joinedBelly(Deck deck, boolean lower) {
    String type =
        "bridge_type lined { max_span = 96 abutments = none underside = belly underside_deep = 2 }";
    BridgeSite site = site(deck, type);
    int last = TypeSite.line(deck.corners(), List.of(0L, 0L)).stations().size() - 1;
    site.bridge.put("from", lower ? 0L : 25L);
    site.bridge.put("to", lower ? 24L : (long) last);
    BridgeDesign design = site.design();
    var joint = new TypeRequest.Joint(0, 24, last, lower, false, false, "bridge other");
    var request = design.over(Ground.level(40)).beside(List.of(joint));
    var belly = new HashSet<Position>();
    TypeLayout.lay(design.type(), request).cells().stream()
        .filter(cell -> Objects.requireNonNull(cell.part()).content().block().equals(BELLY))
        .forEach(cell -> belly.add(cell.at()));
    assertNotEquals(Set.of(), belly);
    return belly;
  }

  private static Map<Position, String> built(BridgeSite site) {
    site.build(site.accept(site.solved()));
    return site.changes();
  }

  /// The lowest block of the deck in each of its columns: of the road's deck under a carried one.
  private static Map<Position, Long> lowest(
      Deck deck, BridgeSite site, Map<Position, String> built) {
    var lowest = new HashMap<Position, Long>();
    if (deck.carried()) {
      var line = StructureLine.read(site.problem());
      for (Position block : CarriedDeck.whole(line, deck.width())) {
        lowest.merge(at(block.x(), 0, block.z()), block.y(), Math::min);
      }
    } else {
      built.forEach((block, name) -> {
        if (name.equals("test:deck")) {
          lowest.merge(at(block.x(), 0, block.z()), block.y(), Math::min);
        }
      });
    }
    return lowest;
  }

  /// What is at or over the deck in the deck's columns.
  private static Map<Position, String> over(
      Map<Position, String> built, Map<Position, Long> lowest) {
    var over = new HashMap<>(built);
    over.keySet()
        .removeIf(block -> {
          Long floor = lowest.get(at(block.x(), 0, block.z()));
          return floor == null || block.y() < floor;
        });
    return over;
  }

  /// Where the underside is not `deep` blocks under each column of the deck, over whatever rock
  /// stands there. Beside a lower column it reaches down to that column's underside, which `filled`
  /// asks for and which is otherwise the most it may do.
  private static List<String> faults(
      Map<Position, String> built,
      Map<Position, Long> lowest,
      long deep,
      ToLongFunction<Position> rock,
      boolean filled) {
    var belly = new HashMap<Position, TreeSet<Long>>();
    built.forEach((block, name) -> {
      if (name.equals(BELLY)) {
        belly.computeIfAbsent(at(block.x(), 0, block.z()), _ -> new TreeSet<>()).add(block.y());
      }
    });
    var faults = new ArrayList<String>();
    if (lowest.isEmpty()) {
      faults.add("no deck");
    }
    lowest.forEach((column, floor) -> {
      long bottom = floor - deep;
      for (long[] side : SIDES) {
        Long next = lowest.get(at(column.x() + side[0], 0, column.z() + side[1]));
        if (next != null && next < floor && floor - next <= 2) {
          bottom = Math.min(bottom, next - deep);
        }
      }
      long over = rock.applyAsLong(column) + 1;
      var held = belly.getOrDefault(column, new TreeSet<>());
      var least = cells(Math.max(filled ? bottom : floor - deep, over), floor);
      var most = cells(Math.max(bottom, over), floor);
      boolean unbroken =
          held.isEmpty() || held.equals(cells(held.first(), Math.max(held.first(), floor)));
      if (!held.containsAll(least) || !most.containsAll(held) || !unbroken) {
        faults.add(column.x() + "," + column.z() + " holds " + held + ", not " + most);
      }
    });
    belly.keySet().stream()
        .filter(column -> !lowest.containsKey(column))
        .forEach(column -> faults.add(column.x() + "," + column.z() + " is beside the deck"));
    return faults.stream().limit(20).toList();
  }

  private static TreeSet<Long> cells(long from, long below) {
    var cells = new TreeSet<Long>();
    for (long y = from; y < below; y++) {
      cells.add(y);
    }
    return cells;
  }

  /// The blocks of the deck that would be seen from below: one with nothing under it, or with
  /// nothing beside it where the column there has its deck higher up.
  private static List<Position> bare(Map<Position, String> built, Map<Position, Long> lowest) {
    var bare = new ArrayList<Position>();
    built.forEach((block, name) -> {
      if (!name.equals("test:deck")) {
        return;
      }
      if (!built.containsKey(at(block.x(), block.y() - 1, block.z()))) {
        bare.add(block);
      }
      for (long[] side : SIDES) {
        var next = at(block.x() + side[0], block.y(), block.z() + side[1]);
        Long floor = lowest.get(at(next.x(), 0, next.z()));
        if (floor != null && floor > block.y() && !built.containsKey(next)) {
          bare.add(block);
        }
      }
    });
    return bare.stream().limit(20).toList();
  }
}
