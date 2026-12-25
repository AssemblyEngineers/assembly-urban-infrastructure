package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Refusal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.LongBinaryOperator;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import urban_infrastructure.authoring.check.CheckMembers;

/// What the layout of a type tells the check it joined, on a level straight line of 64 with a deck
/// 5 wide, so that the rows of the check have something to hold each member to.
final class MembersTest {
  private static CheckMembers members(String type) {
    return TypeLayoutTest.lay(TypeLayoutTest.builtIn(), type, TypeSite.straight(64)).members();
  }

  /// The height of the deck of the straight line.
  private static final long DECK = 64;

  /// The layout of a type on the straight line of 64 over a ground with rock up to `bearing`, but
  /// that the support whose middle is at `left` is left out of it.
  private static CheckMembers over(
      Map<String, Element> types, String name, LongBinaryOperator bearing, long left) {
    var ground =
        new Ground() {
          @Override
          public OptionalLong bearing(long x, long z) {
            return OptionalLong.of(bearing.applyAsLong(x, z));
          }

          @Override
          public long surface(long x, long z) {
            return bearing.applyAsLong(x, z);
          }

          @Override
          public Stand stand(SupportPlace place) {
            return place.station() == left || place.station() == left + 1
                ? Stand.out("keep")
                : Stand.here();
          }

          @Override
          public int abutment(boolean atStart) {
            return 1;
          }

          @Override
          public boolean fallsAway(long x, long z, long top) {
            return false;
          }
        };
    return lay(types, name, 64, ground).members();
  }

  private static TypeLayout lay(
      Map<String, Element> types, String name, long length, Ground ground) {
    var request =
        new TypeRequest(
            TypeSite.straight(length),
            TypeSite.engine(),
            TypeSite.kit(),
            ground,
            TypeSite.ROLES,
            TypeDeck.section(new Name("deck_5")));
    var type =
        StructureType.read(TypeSite.problem(types), new Name(name), StructureType.Kind.BRIDGE);
    return TypeLayout.lay(type, request);
  }

  /// How far along the line a set of blocks reaches.
  private static List<Long> along(Set<Position> blocks) {
    return blocks.stream().map(Position::x).distinct().sorted().toList();
  }

  @Test
  void everyLegIsToldWithItsStationsAndTheOnesThatSetNothingWithTheTopsOfTheirColumns() {
    List<CheckMembers.Support> built =
        over(TypeLayoutTest.builtIn(), "std_piers", (_, _) -> 40, -1).supports();
    long first = built.getFirst().firstStation();
    long last = built.getFirst().lastStation();

    assertEquals(first + 1, last);
    assertEquals(List.of(first, last), along(built.getFirst().column()));

    // Rock up to the soffit under the whole of the first pier, and the second left out.
    List<CheckMembers.Support> told =
        over(
                TypeLayoutTest.builtIn(),
                "std_piers",
                (x, _) -> x >= first && x <= last ? DECK - 1 : 40,
                built.get(1).firstStation())
            .supports();

    assertEquals(built.size(), told.size());
    assertEquals(Set.of(), told.getFirst().cells());
    var heads = new HashSet<Position>();
    for (long x = first; x <= last; x++) {
      heads.add(new Position(x, DECK - 1, 0));
      heads.add(new Position(x, DECK - 1, 1));
    }
    assertEquals(heads, Set.copyOf(told.getFirst().heads()));
    assertEquals(Set.of(), told.get(1).cells());
    assertEquals(List.of(), told.get(1).heads());
  }

  @Test
  void theGuideOfASupportMeetsItsColumnsInTheRockToo() {
    // An anchorage rises 3 past the girder, so rock has to reach that high to take a column of it.
    CheckMembers members =
        over(TypeLayoutTest.builtIn(), "std_suspension", (x, _) -> x < 2 ? DECK + 3 : 40, -1);

    CheckMembers.Support anchorage =
        members.supports().stream()
            .filter(support -> !support.cells().isEmpty() && !support.heads().isEmpty())
            .findFirst()
            .orElseThrow();

    assertTrue(
        members.guides().stream()
            .flatMap(guide -> guide.meets().stream())
            .anyMatch(thing -> thing.containsAll(anchorage.heads())));
  }

  /// Rock at the height of the deck and up to 3 over it: the anchorage stands on the rock until it
  /// takes the whole of its columns, and the girder ends in the rock or against it.
  @ParameterizedTest
  @ValueSource(longs = {0, 1, 2, 3})
  void theGirderLiesAgainstWhatItsAnchorageStandsOn(long over) {
    CheckMembers members =
        over(TypeLayoutTest.builtIn(), "std_suspension", (x, _) -> x < 16 ? DECK + over : 40, -1);

    for (CheckMembers.Guide guide : members.guides()) {
      for (Set<Position> thing : guide.meets()) {
        assertTrue(
            thing.stream().anyMatch(at -> against(guide.cells(), at)),
            () -> "a guide from " + along(guide.cells()).getFirst() + " does not reach");
      }
    }
  }

  private static boolean against(Set<Position> cells, Position at) {
    return cells.stream()
        .anyMatch(cell ->
            Math.abs(cell.x() - at.x()) + Math.abs(cell.y() - at.y()) + Math.abs(cell.z() - at.z())
                <= 1);
  }

  @Test
  void aLegHalfOverRockIsBuiltDownOverItsDrop() {
    CheckMembers.Support pier =
        over(TypeLayoutTest.builtIn(), "std_piers", (_, z) -> z <= 0 ? DECK - 1 : 40, -1)
            .supports()
            .getFirst();

    // The top of the column that the rock stands for is told apart from those that are set.
    assertFalse(pier.heads().isEmpty());
    assertTrue(pier.heads().stream().allMatch(at -> at.z() <= 0 && at.y() == DECK - 1));
    assertEquals(Set.of(1L), pier.column().stream().map(Position::z).collect(Collectors.toSet()));
    // The footing below it is at 41, on the floor at 40.
    assertEquals(41, pier.cells().stream().mapToLong(Position::y).min().orElseThrow());
    assertEquals(42, pier.column().stream().mapToLong(Position::y).min().orElseThrow());
  }

  @Test
  void eachEndOfABraceOnALegIsToldTheLegThatItIsOn() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type rigged {
              guides = [{ name = edge side = both }]
              supports = [{ name = mast part = pier every = 16 side = both across = 2 rise = 6 }]
              braces = [{ brace = hanger from = mast to = edge reach = 1/8 }]
            }
            """);

    List<CheckMembers.Brace> stays = over(types, "rigged", (_, _) -> 40, -1).braces();

    assertEquals(4, stays.size());
    for (CheckMembers.Brace stay : stays) {
      assertTrue(stay.first().contains(stay.blocks().getFirst()), stay.blocks().toString());
    }
  }

  @Test
  void aBraceIsBesideTheDeckWhenBothItsEndsAreOnOneSideOfIt() {
    CheckMembers truss = over(TypeLayoutTest.builtIn(), "std_truss", (_, _) -> 40, -1);

    // The diagonals run along one side, and the beams under the deck from one side to the other.
    Map<Boolean, Long> braces =
        truss.braces().stream()
            .collect(Collectors.groupingBy(CheckMembers.Brace::beside, Collectors.counting()));
    long diagonals = truss.braces().stream().filter(brace -> !brace.first().isEmpty()).count();

    assertEquals(diagonals, braces.get(true));
    assertEquals(truss.braces().size() - diagonals, braces.get(false));
    assertTrue(truss.braces().stream().anyMatch(brace -> !brace.joints().isEmpty()));
  }

  /// Whether the lines of one brace of a type with a guide and a pier at the edge of the deck, and
  /// one of each beside it, are told as beside the deck.
  private static Set<Boolean> besideWith(String brace) {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type strung {
              guides = [
                { name = in side = both up = 3 part = beam },
                { name = out side = both across = 1 up = 3 part = beam }
              ]
              supports = [
                { name = near part = pier every = 16 side = both wide = 1 rise = 6 },
                { name = far part = pier every = 16 side = both across = 2 rise = 6 }
              ]
              braces = [BRACE]
            }
            """
                .replace("BRACE", brace));
    return over(types, "strung", (_, _) -> 40, -1).braces().stream()
        .map(CheckMembers.Brace::beside)
        .collect(Collectors.toSet());
  }

  @Test
  void aBraceWithAnEndAtTheEdgeOfTheDeckIsNotBesideIt() {
    assertEquals(Set.of(false), besideWith("{ brace = hanger from = in to = out every = 8 }"));
    assertEquals(Set.of(false), besideWith("{ brace = hanger from = near to = out reach = 1/8 }"));
    assertEquals(Set.of(true), besideWith("{ brace = hanger from = far to = out reach = 1/8 }"));
  }

  @Test
  void aBridgeWhoseMovedSupportsLeaveARibNoLengthIsTooShortForItsType() {
    var ground =
        new Ground() {
          @Override
          public OptionalLong bearing(long x, long z) {
            return OptionalLong.of(40);
          }

          @Override
          public long surface(long x, long z) {
            return 40;
          }

          // Each springing is moved three stations toward the other.
          @Override
          public Stand stand(SupportPlace place) {
            return Stand.moved(place.station() < 3 ? 3 : -3, "keep");
          }

          @Override
          public int abutment(boolean atStart) {
            return 1;
          }

          @Override
          public boolean fallsAway(long x, long z, long top) {
            return false;
          }
        };

    // std_arch with short springings: its own are 6 long, and no move of them as far as `within`
    // lets them can bring the two ends of its rib together.
    String written = TypeSources.all();
    assertTrue(written.contains("long = 6"));
    Map<String, Element> types = TypeText.read(written.replace("long = 6", "long = 3"));

    var refused = assertThrows(Refusal.class, () -> lay(types, "std_arch", 6, ground));

    assertEquals(
        "The bridge arch is 7 stations long, too short for the type std_arch: its guide rib would"
            + " have no length.",
        refused.getMessage());
  }

  @Test
  void aGuideWhoseColumnIsTheEdgeOfTheDeckIsNotBesideIt() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type edged {
              abutment = stone
              guides = [
                { name = in side = both across = 0 up = -3 part = beam },
                { name = out side = both across = 1 up = -3 part = beam }
              ]
            }
            """);

    assertEquals(
        List.of(false, false, true, true),
        over(types, "edged", (_, _) -> 40, -1).guides().stream()
            .map(CheckMembers.Guide::beside)
            .toList());
  }

  /// How many things each guide is told to meet, in the order the guides are drawn.
  private static List<Integer> meets(CheckMembers members) {
    return members.guides().stream().map(guide -> guide.meets().size()).toList();
  }

  @Test
  void aRibMeetsItsSpringingsAndEveryHangerReachesItAndTheEdge() {
    CheckMembers arch = members("std_arch");

    // Each rib on its two springings. The girders rest on nothing of the type's own.
    assertEquals(List.of(2, 2, 0, 0), meets(arch));
    assertTrue(arch.guides().stream().allMatch(CheckMembers.Guide::beside));
    assertFalse(arch.braces().isEmpty());
    // A hanger or a post has the blocks of the rib at one end and of the girder at the other. A
    // crossbeam, from a guide that is not built, has none at either.
    assertTrue(
        arch.braces().stream()
            .anyMatch(brace -> !brace.first().isEmpty() && !brace.last().isEmpty()));
    assertTrue(
        arch.braces().stream()
            .anyMatch(brace -> brace.first().isEmpty() && brace.last().isEmpty()));
    assertTrue(
        arch.braces().stream()
            .allMatch(brace -> brace.first().isEmpty() == brace.last().isEmpty()));
  }

  @Test
  void theChordsOfATrussMeetTheirBearingsAndEveryDiagonalMeetsBoth() {
    CheckMembers truss = members("std_truss");

    // The bottom chord of each side rests on two bearings, and the top chord on nothing.
    assertEquals(List.of(2, 2, 0, 0), meets(truss));
    long diagonals =
        truss.braces().stream()
            .filter(brace -> !brace.first().isEmpty() && !brace.last().isEmpty())
            .count();
    assertTrue(diagonals > 0, "no diagonal");
  }

  @Test
  void aCableMeetsItsTowersAndTheStaysAndTheGirdersMeetTheAnchorages() {
    CheckMembers hung = members("std_suspension");

    // Each cable, then each stay at the start, each at the end and each girder. The stays come down
    // onto the girders, and the anchorages hold those.
    assertEquals(List.of(3, 3, 0, 0, 1, 1, 2, 2), meets(hung));
    // A cable carries on into the stay at each end of it, and a stay into its cable alone.
    assertEquals(
        List.of(2, 2, 1, 1, 1, 1, 0, 0),
        hung.guides().stream().map(guide -> guide.partners().size()).toList());
  }

  @Test
  void everySupportAtAFixedPlaceIsToldAsOne() {
    for (String type : List.of("std_arch", "std_truss", "std_suspension")) {
      List<CheckMembers.Support> supports = members(type).supports();

      assertTrue(supports.stream().allMatch(CheckMembers.Support::fixed), type);
    }
    assertTrue(members("std_piers").supports().stream().noneMatch(CheckMembers.Support::fixed));
    // A tower and a bearing of the truss stand beside the deck. A bearing 2 wide whose outer column
    // is just outside the deck reaches into its edge.
    assertTrue(members("std_suspension").supports().getFirst().beside());
    assertTrue(members("std_truss").supports().getFirst().beside());
    Map<String, Element> close =
        TypeText.read(
            """
            bridge_type close {
              guides = [{ name = chord side = both across = 1 part = chord }]
              supports = [
                { part = bearing at = 0 to = chord side = both across = 1 },
                { part = bearing at = 1 to = chord side = both across = 1 }
              ]
            }
            """);
    assertFalse(over(close, "close", (_, _) -> 40, -1).supports().getFirst().beside());
  }

  @Test
  void theColumnsOfASupportLeaveItsFootingOut() {
    CheckMembers.Support springing = members("std_arch").supports().getFirst();

    assertFalse(springing.column().isEmpty());
    Set<Position> footing = new java.util.HashSet<>(springing.cells());
    footing.removeAll(springing.column());
    assertFalse(footing.isEmpty());
  }

  /// A guide at the edge of the deck whose points take it to `to` halfway.
  private static boolean besideTheDeck(long to) {
    return swung(to).beside();
  }

  private static CheckMembers.Guide swung(long to) {
    var types =
        TypeText.read(
            "bridge_type t { abutment = stone guides = [{ name = g side = right part = parapet }]"
                + " points = [{ guide = g at = 0 }, { guide = g at = 1/2 across = "
                + to
                + " }] }");
    return lay(types, "t", 16, Ground.level(DECK - 10)).members().guides().getFirst();
  }

  @Test
  void aGuideIsBesideTheDeckWhenAnyOfItsPointsTakesItThere() {
    assertTrue(besideTheDeck(1));
    assertFalse(besideTheDeck(0));
    assertFalse(besideTheDeck(-1));
  }

  /// The blocks of a guide that may stand over the deck, as the check reads where it crosses it.
  private static Set<Position> over(CheckMembers.Guide guide) {
    var over = new HashSet<Position>();
    for (CheckMembers.Crossing crossing : guide.crossings()) {
      long floor = crossing.stands().stream().mapToLong(Position::y).min().orElseThrow();
      crossing.cells().stream().filter(at -> at.y() >= floor).forEach(over::add);
    }
    return over;
  }

  @Test
  void aGuideThatIsBesideTheDeckInPartMayStandOverItInTheRest() {
    // Its points move it out from station 4 on. The deck's right edge is at z 2.
    Set<Position> over = over(swung(1));

    // Stations 0 to 3 are over the deck, and station 4 joins them in the column of the edge.
    assertEquals(List.of(0L, 1L, 2L, 3L, 4L), along(over));
    assertTrue(over.stream().allMatch(at -> at.z() == 2), over.toString());
    assertTrue(swung(1).cells().stream().anyMatch(at -> at.x() > 4 && at.z() == 3));
    // Moved out by 2, the join between its two places beside the deck may not stand over it.
    assertTrue(over(swung(2)).stream().allMatch(at -> at.z() == 2));
    assertEquals(Set.of(), over(swung(0)));
    assertEquals(Set.of(), over(members("std_arch").guides().getFirst()));
  }

  /// The blocks of a guide at the left of a deck 5 wide that steps at station 8 from beside it, a
  /// height over the deck's surface, to a column over the deck and some blocks higher.
  private static Set<Position> stepped(long up, long across, long rise) {
    var types =
        TypeText.read(
            "bridge_type t { abutment = stone guides = [{ name = g side = left across = 1 up = "
                + up
                + " join = steps part = parapet }] points = [{ guide = g at = 0 },"
                + " { guide = g at = 1/2 up = "
                + rise
                + " across = "
                + across
                + " }] }");
    return lay(types, "t", 16, Ground.level(DECK - 10)).members().guides().getFirst().cells();
  }

  /// Whether the station before the step takes the columns in, not the station after it out.
  private static boolean filledBeforeTheStep(Set<Position> cells) {
    return cells.stream().noneMatch(at -> at.x() == 8 && at.z() == -3);
  }

  @Test
  void fillsAStepAtTheOuterStationUnlessThatPutsABlockInTheRoad() {
    // Into the column at the edge of the deck, which is not the road.
    assertTrue(filledBeforeTheStep(stepped(1, -1, 3)));
    // At the height of the deck's surface, which is not the road either.
    assertTrue(filledBeforeTheStep(stepped(0, -2, 1)));
    // 4 over the surface, the top of the clear height.
    assertFalse(filledBeforeTheStep(stepped(4, -2, 3)));
    // To the middle column, 1 higher: the fill over the road is no lower than the guide there.
    assertFalse(filledBeforeTheStep(stepped(1, -3, 1)));
  }

  @Test
  void countsAFillBetweenTwoStationsOverTheDeckFromTheLowerOfTheirLowestBlocks() {
    // A guide 2 deep that steps at station 8 from the column at the edge of the deck to the one
    // inside it, 1 higher. The station before the step takes the columns in, over the road. It is
    // beside the deck at its end.
    var types =
        TypeText.read(
            "bridge_type t { abutment = stone guides = [{ name = g side = left up = 2 deep = 2"
                + " join = steps part = parapet }] points = [{ guide = g at = 0 },"
                + " { guide = g at = 1/2 up = 1 across = -1 }, { guide = g at = 1 across = 1 }] }");

    CheckMembers.Guide guide =
        lay(types, "t", 16, Ground.level(DECK - 10)).members().guides().getFirst();

    // The check counts from the lowest block of the guide too.
    assertTrue(over(guide).contains(new Position(7, DECK + 1, -1)), guide.cells().toString());
  }

  @Test
  void aBraceIsBesideTheDeckAtTheStationsWhereItsGuidesAre() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type posted {
              abutment = stone
              guides = [
                { name = low side = right up = 1 part = beam },
                { name = high side = right up = 5 part = beam }
              ]
              points = [
                { guide = low at = 0 }, { guide = low at = 1 across = 1 },
                { guide = high at = 0 }, { guide = high at = 1 across = 1 }
              ]
              braces = [{ brace = x from = low to = high every = 4 }]
            }
            """);

    CheckMembers members = lay(types, "posted", 16, Ground.level(DECK - 10)).members();

    assertEquals(
        List.of(false, false, true, true, true),
        members.braces().stream().map(CheckMembers.Brace::beside).toList());
  }

  /// A pier under a guide that is written at `across` and moved `by` along its whole length, with a
  /// brace from the pier to that guide and one to a guide that stands beside the deck.
  private static CheckMembers moved(long across, long by) {
    var types =
        TypeText.read(
            """
            bridge_type t {
              abutment = stone
              guides = [
                { name = g side = both across = %d up = 6 part = beam },
                { name = h side = both across = 3 up = 6 part = beam }
              ]
              points = [{ guide = g at = 0 across = %d }, { guide = g at = 1 across = %d }]
              supports = [{ part = pier at = 1/2 to = g side = both across = %d long = 1 wide = 1 }]
              braces = [{ brace = x from = p to = g reach = 1/4 },
                { brace = x from = p to = h reach = 1/4 }]
            }
            """
                .replace("part = pier", "name = p part = pier")
                .formatted(across, by, by, across));
    return lay(types, "t", 16, Ground.level(DECK - 10)).members();
  }

  @Test
  void aSupportAndItsBraceAreBesideTheDeckWhereTheyStandAndNotWhereTheyAreWritten() {
    CheckMembers in = moved(1, -2);
    CheckMembers out = moved(-1, 2);

    assertEquals(
        List.of(false, false), in.supports().stream().map(CheckMembers.Support::beside).toList());
    assertEquals(
        List.of(true, true), out.supports().stream().map(CheckMembers.Support::beside).toList());
    // The line to the guide beside the deck is not beside it either, for its end on the pier.
    assertFalse(in.braces().isEmpty());
    assertTrue(in.braces().stream().noneMatch(CheckMembers.Brace::beside));
    assertTrue(out.braces().stream().allMatch(CheckMembers.Brace::beside));
  }
}
