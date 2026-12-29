package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.OverlayLine;
import org.assemblyengine.authoring.api.OverlayStyle;
import org.assemblyengine.authoring.api.Pick;
import org.assemblyengine.authoring.api.RangeLine;
import org.assemblyengine.authoring.api.SequenceGesture;
import org.assemblyengine.authoring.api.SequenceInput;
import org.assemblyengine.authoring.api.Session;
import org.assemblyengine.authoring.api.ToolDeclaration;
import org.assemblyengine.authoring.api.ToolInputRefused;
import org.assemblyengine.authoring.api.ToolRange;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

final class FixturesToolTest {
  private static final List<Position> PATH =
      List.of(new Position(0, 64, 0), new Position(20, 66, 0), new Position(20, 66, 12));
  private static final String DRAWN = "path = [[0,64,0],[20,66,0],[20,66,12]]";
  private static final String NEW_PART = "part = lamp_single";
  private static final String NEW_EVERY = "every = 8";
  private static final String NEW_FACES = "faces = road";

  /// The words of `side`, by the value the Engine gives each.
  private static final int LEFT = 0;

  private static final int BOTH = 2;
  private static final int CENTER = 3;

  private static ToolDeclaration declared() {
    var tools = new ArrayList<ToolDeclaration>();
    FixturesTool.register(
        (AuthoringRegistry)
            Proxy.newProxyInstance(
                AuthoringRegistry.class.getClassLoader(),
                new Class<?>[] {AuthoringRegistry.class},
                (_, _, arguments) -> {
                  tools.add((ToolDeclaration) arguments[0]);
                  return null;
                }));
    assertEquals(1, tools.size());
    return tools.getFirst();
  }

  /// A session on an element that writes these members. As the Engine's element does, it refuses to
  /// be asked whether it has a required one, which of this kind is `part`.
  private static Session begin(Map<String, Object> members) {
    return declared()
        .tool()
        .begin(
            (Element)
                Proxy.newProxyInstance(
                    Element.class.getClassLoader(),
                    new Class<?>[] {Element.class},
                    (_, method, arguments) -> {
                      var name = ((Name) arguments[0]).text();
                      if (!method.getName().equals("has")) return members.get(name);
                      if (name.equals("part")) throw new IllegalArgumentException(name);
                      return members.containsKey(name);
                    }));
  }

  /// A session on an element that the design does not have yet.
  private static Session onNewElement() {
    return declared().tool().scratch(new Name("fixtures"), new Name("lamps"));
  }

  private static List<String> draw(Session session, List<Position> points) {
    session.gesture(new SequenceInput(points));
    return written(session);
  }

  /// Picks bridges that are solved and have a parapet at each side.
  private static void pickStructure(Session session, String... elements) {
    var picked = Stream.of(elements).map(name -> solved(name, "parapet_left", "parapet_right"));
    pickElements(session, "structure", picked.toArray(Element[]::new));
  }

  /// A bridge that carries a road, so that it has no line of its own, solved with these slots.
  private static Element solved(String name, String... slots) {
    return BridgeToolTest.host(name, Map.of("solved", slotFile(slots)));
  }

  private static ByteBuffer slotFile(String... slots) {
    return FixtureSlotTest.wall(List.of(), "minecraft:stone_bricks", 0, List.of(), List.of(slots));
  }

  private static void pickRoad(Session session, String... elements) {
    pick(session, "road", elements);
  }

  private static void pick(Session session, String pick, String... elements) {
    session.pick(new Name(pick), List.of(elements).stream().map(Name::new).toList());
  }

  private static void range(Session session, long from, long to) {
    session.range(new Name("stations"), new Rational(from, 1), new Rational(to, 1));
  }

  private static List<String> written(Session session) {
    return session.commit().edits().stream()
        .map((Edit edit) -> edit.member().text() + " = " + edit.text())
        .toList();
  }

  private static void assertRefused(Session session, Runnable input) {
    var before = written(session);

    assertThrows(ToolInputRefused.class, input::run);
    assertEquals(before, written(session));
  }

  @Test
  void takesADrawnPathAPickedStructureOrAPickedRoadAndStations() {
    ToolDeclaration tool = declared();

    assertEquals(List.of(new Name("fixtures")), tool.kinds());
    assertEquals(new SequenceGesture(2, 1024, false), tool.gesture().orElseThrow());
    assertEquals(
        List.of(
            new Pick(new Name("structure"), List.of(new Name("bridge")), 0, 1),
            new Pick(new Name("road"), List.of(new Name("road")), 0, 1)),
        tool.picks());
    assertEquals(List.of(new ToolRange(new Name("stations"))), tool.ranges());
  }

  /// A host whose line at `member` is level and runs along x, solved with a parapet at each side.
  private static Element straight(String name, String member, int length) {
    var corners = List.of(new Position(0, 64, 0), new Position(length, 64, 0));
    var solved = slotFile("parapet_left", "parapet_right");
    return BridgeToolTest.host(name, Map.of(member, corners, "solved", solved));
  }

  private static List<Position> stationsAlongX(int length) {
    return IntStream.rangeClosed(0, length).mapToObj(x -> new Position(x, 64, 0)).toList();
  }

  private static List<List<Position>> shown(Session session) {
    return session.state().lines().stream().map(RangeLine::cells).toList();
  }

  private static void pickElements(Session session, String pick, Element... elements) {
    session.pickElements(new Name(pick), List.of(elements));
  }

  @Test
  void givesTheStationsOfAPickedRoadOrOfAStructureOnItsOwnPath() {
    Session road = onNewElement();
    Session bridge = onNewElement();

    pickElements(road, "road", straight("main_street", "line", 3));
    pickElements(bridge, "structure", straight("arch", "path", 4));

    assertEquals(List.of(stationsAlongX(3)), shown(road));
    assertEquals(List.of(stationsAlongX(4)), shown(bridge));
    range(bridge, 1, 2);
    assertEquals(List.of(stationsAlongX(4)), shown(bridge));
  }

  private static final List<String> ON_ROAD =
      List.of("carries = main_street", "side = both", "offset = 5", NEW_EVERY, NEW_PART, NEW_FACES);

  private static List<String> onRoadThen(String... ends) {
    var written = new ArrayList<>(ON_ROAD);
    written.addAll(List.of(ends));
    return written;
  }

  @Test
  void writesNewStationsAsPositionsOnARoadAndAsStationsOnABridge() {
    Session road = onNewElement();
    Session bridge = onNewElement();
    pickElements(road, "road", straight("main_street", "line", 8));
    pickElements(bridge, "structure", straight("arch", "path", 8));

    range(road, 2, 6);
    range(bridge, 2, 6);

    assertEquals(onRoadThen("from_at = [2,64,0]", "to_at = [6,64,0]"), written(road));
    assertEquals(
        List.of(
            "carries = arch",
            "slot = parapet",
            NEW_EVERY,
            NEW_PART,
            NEW_FACES,
            "from = 2",
            "to = 6"),
        written(bridge));
  }

  @Test
  void writesStationsGivenOnABridgeAsPositionsOnceTheyAreOnARoad() {
    Session session = onNewElement();
    pickElements(session, "structure", straight("arch", "path", 8));
    range(session, 2, 6);

    pickElements(session, "structure");
    pickElements(session, "road", straight("main_street", "line", 8));

    assertEquals(onRoadThen("from_at = [2,64,0]", "to_at = [6,64,0]"), written(session));
  }

  @Test
  void keepsTheFormOfASavedElementOnARoad() {
    var stations =
        Map.<String, Object>of("carries", new Name("road"), "part", "bollard", "from", 1L);
    var positions =
        Map.<String, Object>of(
            "carries", new Name("road"), "part", "bollard", "from_at", List.of());
    Session station = begin(stations);
    Session position = begin(positions);
    pickElements(station, "road", straight("main_street", "line", 8));
    pickElements(position, "road", straight("main_street", "line", 8));

    range(station, 2, 6);
    range(position, 2, 6);

    assertEquals(List.of("carries = main_street", "from = 2", "to = 6"), written(station));
    assertEquals(
        List.of("carries = main_street", "from_at = [2,64,0]", "to_at = [6,64,0]"),
        written(position));
  }

  @Test
  void saysWhyASavedElementWithPositionsTakesNoStations() {
    var members =
        Map.<String, Object>of("carries", new Name("arch"), "slot", "parapet", "to_at", List.of());
    Session slotted = begin(members);
    Session unpicked = begin(Map.of("carries", new Name("road"), "from_at", List.of()));
    Session lineless = begin(Map.of("from_at", List.of()));
    pickElements(lineless, "road", BridgeToolTest.host("main_street", Map.of()));
    Session bridge = begin(members);
    pickElements(bridge, "structure", straight("arch", "path", 8));

    assertEquals(
        "An end of this stretch is a position, which the tool takes from the road's line. Pick the"
            + " road first.",
        BridgeToolTest.reason(() -> range(unpicked, 1, 3)));
    // Its slot lets it take no road, so it is not told to pick one.
    assertEquals(
        "An end of this stretch is a position, and the tool takes none from a bridge. Type the"
            + " position in the Inspector or the text.",
        BridgeToolTest.reason(() -> range(slotted, 1, 3)));
    assertEquals(
        "An end of this stretch is a position, and the tool cannot read this road's line. Type the"
            + " position in the Inspector or the text.",
        BridgeToolTest.reason(() -> range(lineless, 1, 3)));
    assertEquals(
        "An end of this stretch is a position, and the tool takes none from a bridge. Type the"
            + " position in the Inspector or the text.",
        BridgeToolTest.reason(() -> range(bridge, 1, 3)));
    assertEquals(List.of("carries = arch"), written(bridge));
  }

  @Test
  void refusesAPickThatCannotTakeTheStationsAndKeepsWhatItHad() {
    var bridge = straight("arch", "path", 8);
    var street = straight("main_street", "line", 8);
    for (var saved :
        List.of(
            Map.<String, Object>of("from_at", List.of(), "part", "bollard"),
            Map.<String, Object>of("from_at", List.of(), "to", 9L, "part", "bollard"))) {
      Session session = begin(saved);
      pickElements(session, "road", street);
      range(session, 2, 6);
      var accepted = written(session);
      pickElements(session, "road");

      assertEquals(
          "An end of this stretch is a position, and the tool takes none from a bridge. Type the"
              + " position in the Inspector or the text.",
          BridgeToolTest.reason(() -> pickElements(session, "structure", bridge)));
      assertEquals(
          "An end of this stretch is a position, and the tool cannot read this road's line. Type"
              + " the position in the Inspector or the text.",
          BridgeToolTest.reason(() -> pickRoad(session, "main_street")));
      assertEquals(List.of(), written(session));
      assertEquals(List.of(), session.state().lines());
      pickElements(session, "road", street);
      assertEquals(accepted, written(session));
    }
  }

  @Test
  void takesABridgeForASavedPositionOnceTheStationsAreDropped() {
    Session session = begin(Map.of("from_at", List.of(), "part", "bollard"));
    pickElements(session, "road", straight("main_street", "line", 8));
    range(session, 2, 6);
    pickElements(session, "road", straight("other_street", "line", 8));

    pickElements(session, "road");
    pickElements(session, "structure", straight("arch", "path", 8));

    assertEquals(List.of("carries = arch", "slot = parapet"), written(session));
  }

  @Test
  void givesNoLineForAStructureThatCarriesARoad() {
    Session session = onNewElement();

    var members =
        Map.<String, Object>of(
            "carries", new Name("road"), "solved", slotFile("parapet_left", "parapet_right"));
    pickElements(session, "structure", BridgeToolTest.host("arch", members));

    assertEquals(List.of(), session.state().lines());
    assertEquals(
        List.of("carries = arch", "slot = parapet", NEW_EVERY, NEW_PART, NEW_FACES),
        written(session));
  }

  @Test
  void keepsTheLineOfOnePickWhenTheOtherIsClearedAndDropsItWithItsOwn() {
    Session session = onNewElement();
    pickElements(session, "road", straight("main_street", "line", 3));

    pickElements(session, "structure");

    assertEquals(List.of(stationsAlongX(3)), shown(session));
    pickElements(session, "road");
    assertEquals(List.of(), session.state().lines());
    pickElements(session, "road", straight("main_street", "line", 3));
    pickRoad(session, "other_street");
    assertEquals(List.of(), session.state().lines());
    pickElements(session, "road");
    pickElements(session, "structure", straight("arch", "path", 4));
    pickStructure(session, "other_bridge");
    assertEquals(List.of(), session.state().lines());
  }

  @Test
  void dropsTheStationsOfOneRoadWhenAnotherIsPicked() {
    Session session = onNewElement();
    pickRoad(session, "main_street");
    range(session, 1, 2);
    pickRoad(session);

    pickRoad(session, "other_street");
    var moved = written(session);
    range(session, 3, 4);
    pickRoad(session, "other_street");

    var onRoad =
        List.of(
            "carries = other_street", "side = both", "offset = 5", NEW_EVERY, NEW_PART, NEW_FACES);
    assertEquals(onRoad, moved);
    var narrowed = new ArrayList<>(onRoad);
    narrowed.addAll(List.of("from = 3", "to = 4"));
    assertEquals(narrowed, written(session));
  }

  @Test
  void saysWhyAnElementCannotBePicked() {
    var bridge = straight("arch", "path", 4);
    var street = straight("main_street", "line", 3);
    Session drawn = onNewElement();
    draw(drawn, PATH);
    Session onRoad = onNewElement();
    pickElements(onRoad, "road", street);
    Session onBridge = onNewElement();
    pickElements(onBridge, "structure", bridge);

    assertEquals(
        "Fixtures with a path of their own cannot be put on a picked element.",
        BridgeToolTest.reason(() -> pickElements(drawn, "road", street)));
    assertEquals(
        "The tool cannot take away what these fixtures carry. Pick another to replace it.",
        BridgeToolTest.reason(() -> pickStructure(begin(Map.of("carries", new Name("arch"))))));
    assertEquals(
        "These fixtures write a side, offset, radius or max_grade, or follow a line, so they cannot"
            + " go to a slot.",
        BridgeToolTest.reason(
            () -> pickElements(begin(Map.of("offset", 2L)), "structure", bridge)));
    assertEquals(
        "These fixtures write a slot or radius, or a side and offset that do not fit beside a road.",
        BridgeToolTest.reason(
            () -> pickElements(begin(Map.of("slot", "parapet")), "road", street)));
    assertEquals(
        "A road is picked already. Clear it first.",
        BridgeToolTest.reason(() -> pickElements(onRoad, "structure", bridge)));
    assertEquals(
        "A structure is picked already. Clear it first.",
        BridgeToolTest.reason(() -> pickElements(onBridge, "road", street)));
    assertEquals(List.of(stationsAlongX(3)), shown(onRoad));
  }

  @Test
  void writesThePathAndAPartForANewElement() {
    assertEquals(List.of(DRAWN, NEW_PART), draw(onNewElement(), PATH));
  }

  @Test
  void showsTheDrawnLine() {
    var shown = onNewElement().gesture(new SequenceInput(PATH)).overlay();

    assertEquals(List.of(new OverlayLine(PATH, OverlayStyle.PROPOSED)), shown);
  }

  @Test
  void putsANewElementAtTheParapetOfAPickedStructure() {
    Session session = onNewElement();

    pickStructure(session, "arch");

    assertEquals(
        List.of("carries = arch", "slot = parapet", NEW_EVERY, NEW_PART, NEW_FACES),
        written(session));
  }

  @Test
  void writesTheParapetThatASolvedBridgeHas() {
    Session session = onNewElement();
    var file = BridgeSite.straight("std_piers", 40).valley(40).solved().data();

    pickElements(session, "structure", BridgeToolTest.host("arch", Map.of("solved", file)));

    assertEquals(
        List.of("carries = arch", "slot = parapet", NEW_EVERY, NEW_PART, NEW_FACES),
        written(session));
  }

  @Test
  void refusesAStructureWithoutSlotsAndSaysThatAPathWorksInstead() {
    Session session = onNewElement();

    String reason = BridgeToolTest.reason(() -> pickElements(session, "structure", solved("arch")));

    assertEquals(
        "arch has no slots, so no part can go to one. Draw the fixtures with a path of their own"
            + " instead.",
        reason);
    assertEquals(List.of(), written(session));
    assertEquals(List.of(DRAWN, NEW_PART), draw(session, PATH));
  }

  @Test
  void writesAParapetWhereThereIsOneAndOtherwiseTheFirstSlot() {
    assertEquals("slot = parapet", slotOn("deck", "parapet_left", "parapet_right"));
    assertEquals("slot = parapet", slotOn("deck", "parapet"));
    assertEquals("slot = rail", slotOn("rail_right", "rail_left", "deck"));
    assertEquals("slot = deck", slotOn("deck", "rail_left", "rail_right"));
    assertEquals("slot = parapet_left", slotOn("parapet_left"));
    assertEquals("slot = rail_right", slotOn("rail_right", "deck"));
  }

  /// The slot written for new fixtures on a structure with these.
  private static String slotOn(String... slots) {
    Session session = onNewElement();
    pickElements(session, "structure", solved("arch", slots));
    return written(session).get(1);
  }

  @Test
  void saysWhyABridgeWithUnknownSlotsCannotBePicked() {
    Session session = onNewElement();
    var unsolved = BridgeToolTest.host("arch", Map.of());
    var damaged =
        BridgeToolTest.host("arch", Map.of("solved", ByteBuffer.wrap(new byte[] {1, 2, 3, 4})));

    assertEquals(
        "arch is not solved, so its slots are unknown. Solve it, then pick it again.",
        BridgeToolTest.reason(() -> pickElements(session, "structure", unsolved)));
    assertEquals(
        "The solved file of arch cannot be read. Solve it again, then pick it.",
        BridgeToolTest.reason(() -> pickElements(session, "structure", damaged)));
    assertEquals(
        "The tool cannot read the slots of arch. Solve it, then pick it again.",
        BridgeToolTest.reason(() -> pick(session, "structure", "arch")));
    assertEquals(List.of(), written(session));
  }

  @Test
  void keepsTheSlotOfASavedElementAsItIsWritten() {
    var members =
        Map.<String, Object>of("carries", new Name("arch"), "slot", "deck", "part", "bollard");

    Session same = begin(members);
    pickElements(same, "structure", solved("arch"));
    Session unsolved = begin(members);
    pickElements(unsolved, "structure", BridgeToolTest.host("over", Map.of()));
    Session unread = begin(members);
    pick(unread, "structure", "over");
    Session lacking = begin(members);
    pickElements(lacking, "structure", solved("over", "rail"));

    assertEquals(List.of("carries = arch"), written(same));
    assertEquals(List.of("carries = over"), written(unsolved));
    assertEquals(List.of("carries = over"), written(unread));
    assertEquals(List.of("carries = over"), written(lacking));
    assertEquals(
        "over has no slots, so no part can go to one. Pick a structure that has one.",
        BridgeToolTest.reason(() -> pickElements(begin(members), "structure", solved("over"))));
  }

  @Test
  void putsANewElementBesideBothSidesOfAPickedRoad() {
    Session session = onNewElement();

    pickRoad(session, "main_street");

    assertEquals(
        List.of(
            "carries = main_street", "side = both", "offset = 5", NEW_EVERY, NEW_PART, NEW_FACES),
        written(session));
  }

  @Test
  void narrowsAPickedStructureOrRoadToStations() {
    Session structure = onNewElement();
    Session road = onNewElement();
    pickStructure(structure, "arch");
    pickRoad(road, "main_street");

    range(structure, 4, 40);
    range(road, 0, 1_048_575);

    assertEquals(
        List.of(
            "carries = arch",
            "slot = parapet",
            NEW_EVERY,
            NEW_PART,
            NEW_FACES,
            "from = 4",
            "to = 40"),
        written(structure));
    assertEquals(
        List.of(
            "carries = main_street",
            "side = both",
            "offset = 5",
            NEW_EVERY,
            NEW_PART,
            NEW_FACES,
            "from = 0",
            "to = 1048575"),
        written(road));
  }

  @Test
  void takesNothingElseBesideAPickedStructure() {
    Session session = onNewElement();
    pickStructure(session, "arch");

    assertRefused(session, () -> pickRoad(session, "main_street"));
    assertRefused(session, () -> draw(session, PATH));
    pickRoad(session);
    assertEquals(
        List.of("carries = arch", "slot = parapet", NEW_EVERY, NEW_PART, NEW_FACES),
        written(session));
  }

  @Test
  void takesNothingElseBesideAPickedRoad() {
    Session session = onNewElement();
    pickRoad(session, "main_street");

    assertRefused(session, () -> pickStructure(session, "arch"));
    assertRefused(session, () -> draw(session, PATH));
    pickStructure(session);
    assertEquals(6, written(session).size());
  }

  @Test
  void takesNoPickAndNoStationsBesideADrawnPath() {
    Session session = onNewElement();
    draw(session, PATH);

    assertRefused(session, () -> pickStructure(session, "arch"));
    assertRefused(session, () -> pickRoad(session, "main_street"));
    assertRefused(session, () -> pickRoad(session));
    assertRefused(session, () -> range(session, 1, 2));
  }

  @Test
  void keepsTheStationsWhileNothingIsPicked() {
    Session session = onNewElement();
    pickRoad(session, "main_street");
    range(session, 1, 2);

    pickRoad(session);
    var cleared = written(session);

    assertEquals(List.of(), cleared);
    assertRefused(session, () -> range(session, 1, 2));
    pickStructure(session, "arch");
    assertEquals(
        List.of(
            "carries = arch",
            "slot = parapet",
            NEW_EVERY,
            NEW_PART,
            NEW_FACES,
            "from = 1",
            "to = 2"),
        written(session));
    pickStructure(session);
    assertEquals(List.of(DRAWN, NEW_PART), draw(session, PATH));
  }

  @Test
  void refusesStationsThatAreNoStretch() {
    Session session = onNewElement();
    assertRefused(session, () -> range(session, 1, 2));
    pickRoad(session, "main_street");
    var stations = new Name("stations");
    var half = new Rational(5, 2);

    assertRefused(session, () -> range(session, -1, 2));
    assertRefused(session, () -> range(session, 2, 2));
    assertRefused(session, () -> range(session, 3, 2));
    assertRefused(session, () -> range(session, 0, 1_048_576));
    assertRefused(session, () -> session.range(stations, half, new Rational(9, 1)));
    assertRefused(session, () -> session.range(stations, new Rational(1, 1), half));
    assertRefused(
        session, () -> session.range(new Name("every"), new Rational(1, 1), new Rational(2, 1)));
  }

  @Test
  void refusesThePickOfSomethingElse() {
    Session session = onNewElement();

    assertRefused(session, () -> pick(session, "host", "arch"));
    assertRefused(session, () -> pickStructure(session, "arch", "over"));
    assertRefused(session, () -> pickRoad(session, "a", "b"));
  }

  @Test
  void refusesAPathThatCannotBeOne() {
    Session session = onNewElement();
    var twice = List.of(new Position(0, 64, 0), new Position(0, 70, 0));
    var tooMany = IntStream.range(0, 1025).mapToObj(x -> new Position(x, 64, 0)).toList();
    Session rounded = begin(Map.of("radius", List.of(0L, 4L)));

    assertRefused(session, () -> draw(session, PATH.subList(0, 1)));
    assertRefused(session, () -> draw(session, twice));
    assertRefused(session, () -> draw(session, tooMany));
    assertRefused(rounded, () -> draw(rounded, PATH));
    assertEquals(List.of(DRAWN), draw(begin(Map.of("radius", List.of(4L))), PATH));
  }

  @Test
  void movesASavedElementAtASlotToAnotherStructure() {
    var members =
        Map.<String, Object>of("carries", new Name("arch"), "slot", "deck", "part", "bollard");
    Session session = begin(members);

    assertRefused(session, () -> pickRoad(session, "main_street"));
    assertRefused(session, () -> draw(session, PATH));
    assertRefused(session, () -> pickStructure(session));
    assertRefused(session, () -> pickRoad(session));
    pickStructure(session, "over");
    range(session, 3, 9);

    assertEquals(List.of("carries = over", "from = 3", "to = 9"), written(session));
  }

  @Test
  void movesASavedElementOnARoadToAnotherRoadAndAddsNoSideOrOffset() {
    for (var members :
        List.of(
            Map.<String, Object>of("carries", new Name("road"), "part", "bollard"),
            Map.<String, Object>of(
                "carries", new Name("road"), "part", "bollard", "side", BOTH, "offset", 5L))) {
      Session session = begin(members);

      assertRefused(session, () -> pickStructure(session, "arch"));
      assertRefused(session, () -> draw(session, PATH));
      assertRefused(session, () -> pickRoad(session));
      pickRoad(session, "other_street");

      assertEquals(List.of("carries = other_street"), written(session));
    }
  }

  @Test
  void redrawsASavedPathAndTakesNothingElse() {
    Session session =
        begin(Map.of("path", List.of(), "part", "bollard", "side", LEFT, "offset", 2L));

    assertRefused(session, () -> pickStructure(session, "arch"));
    assertRefused(session, () -> pickRoad(session, "main_street"));
    assertRefused(session, () -> pickRoad(session));
    assertRefused(session, () -> range(session, 1, 2));

    assertEquals(List.of(DRAWN), draw(session, PATH));
  }

  @Test
  void givesNoPartToASavedElementWhichHasToNameItsOwn() {
    Session session = begin(Map.of());

    pickStructure(session, "over");

    assertEquals(List.of("carries = over", "slot = parapet"), written(session));
  }

  @Test
  void putsASavedElementWithNoLineAtNoSlotBesideWhatASlotDoesNotAllow() {
    for (var written :
        List.of(
            Map.<String, Object>of("side", LEFT),
            Map.<String, Object>of("offset", 2L),
            Map.<String, Object>of("radius", List.of()),
            Map.<String, Object>of("max_grade", new Rational(1, 6)))) {
      Session session = begin(written);

      assertRefused(session, () -> pickStructure(session, "arch"));
    }
  }

  @Test
  void putsASavedElementWithNoLineBesideNoRoadThatItsSlotOrRadiiDoNotAllow() {
    for (var written :
        List.of(
            Map.<String, Object>of("slot", "parapet"),
            Map.<String, Object>of("radius", List.of()))) {
      Session session = begin(written);

      assertRefused(session, () -> pickRoad(session, "main_street"));
    }
  }

  @Test
  void givesASavedElementWithNoLineNoPathBesideItsSlotOrStations() {
    for (var written :
        List.of(
            Map.<String, Object>of("slot", "parapet"),
            Map.<String, Object>of("from", 4L),
            Map.<String, Object>of("to", 9L),
            Map.<String, Object>of("from_at", List.of()),
            Map.<String, Object>of("to_at", List.of()))) {
      Session session = begin(written);

      assertRefused(session, () -> draw(session, PATH));
    }
    var onItsPath = Map.<String, Object>of("path", List.of(), "from", 4L, "part", "bollard");
    assertEquals(List.of(DRAWN), draw(begin(onItsPath), PATH));
  }

  @Test
  void keepsTheSideAndOffsetThatASavedElementWithNoLineWrites() {
    assertEquals(
        List.of("carries = road", "offset = 5"), onRoad(Map.of("side", LEFT, "part", "bollard")));
    assertEquals(List.of("carries = road"), onRoad(Map.of("side", CENTER, "part", "bollard")));
    assertEquals(
        List.of("carries = road"), onRoad(Map.of("side", LEFT, "offset", 2L, "part", "bollard")));
    assertEquals(
        List.of("carries = road", "side = both"), onRoad(Map.of("offset", 2L, "part", "bollard")));
  }

  private static List<String> onRoad(Map<String, Object> members) {
    Session session = begin(members);
    pickRoad(session, "road");
    return written(session);
  }

  @Test
  void refusesAFormThatLeavesSideAndOffsetAsTheSolverRefusesThem() {
    for (var written :
        List.of(
            Map.<String, Object>of("side", BOTH, "offset", 0L),
            Map.<String, Object>of("side", CENTER, "offset", 3L))) {
      Session session = begin(written);

      assertRefused(session, () -> pickRoad(session, "road"));
      assertRefused(session, () -> draw(session, PATH));
    }
    Session zero = begin(Map.of("offset", 0L));
    assertRefused(zero, () -> pickRoad(zero, "road"));
    Session carried = begin(Map.of("carries", new Name("road"), "side", BOTH));
    assertRefused(carried, () -> pickRoad(carried, "other_street"));
  }

  @Test
  void dropsTheDrawingWhenItIsCancelled() {
    Session session = onNewElement();
    session.gesture(new SequenceInput(PATH));

    session.cancel();

    assertEquals(List.of(), session.commit().edits());
  }
}
