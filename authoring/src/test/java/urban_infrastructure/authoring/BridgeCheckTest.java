package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.check.CheckClearance;
import urban_infrastructure.authoring.check.CheckRequest;

final class BridgeCheckTest {
  private static CheckRequest request(BridgeDesign design, TypeLayout layout, Lowered lowered) {
    var context =
        new StructureContext(
            design.problem(), design.world(), design.ground(), new BridgeStructure(design));
    StructureRecord record = StructureRecord.open(design.problem());
    StructureChanges changes = StructureChanges.of(context, record, lowered, Set.of());
    return StructureSolver.request(context, record, layout, lowered, changes);
  }

  /// What the solver asks the check about a site's bridge, over level ground.
  private static CheckRequest asked(BridgeSite site) {
    BridgeDesign design = site.design();
    TypeLayout layout = TypeLayout.lay(design.type(), design.over(Ground.level(40)));
    var lowered = (Lowered) design.problem().lower(layout.forms());
    return request(design, layout, lowered);
  }

  private static BridgeSite carrying(long from, long to) {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(80, 64, 0)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", from);
    site.bridge.put("to", to);
    return site;
  }

  @Test
  void givesTheWholeCarriedDeckAndThatOfTheStretchApart() {
    CheckRequest request = asked(carrying(20, 60));

    assertTrue(request.carried().contains(new Position(80, 64, 2)));
    assertEquals(41 * 5, request.carriedStretch().size());
    assertTrue(request.carriedStretch().stream().allMatch(at -> at.x() >= 20 && at.x() <= 60));
  }

  @Test
  void givesBothHeightsOfAColumnThatTheCarriedRoadPassesTwice() {
    // A road that climbs on a loop and comes back over its own start, past the carried stations.
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.road.put(
        "line",
        List.of(
            new Position(0, 64, 0),
            new Position(40, 64, 0),
            new Position(40, 71, 20),
            new Position(20, 71, 20),
            new Position(20, 71, -20)));
    site.road.put("width", 3L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", 0L);
    site.bridge.put("to", 30L);

    CheckRequest request = asked(site);

    assertTrue(request.carried().contains(new Position(20, 64, 0)));
    assertTrue(request.carried().contains(new Position(20, 71, 0)));
  }

  @Test
  void givesEachRoadCrossedWithTheClearHeightOverRoads() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.road.put("line", List.of(new Position(20, 50, -30), new Position(20, 50, 30)));
    site.road.put("width", 3L);
    site.bridge.put("crosses", List.of("road"));
    site.settings.put("clear_over_road", 9L);

    List<CheckClearance> roads = asked(site).roads();

    assertEquals(1, roads.size());
    assertEquals(9, roads.getFirst().clear());
    assertTrue(roads.getFirst().cells().contains(new Position(19, 50, 30)));
  }

  /// The lowest cell of the deck and of what hangs from it in each column, at its own height.
  private static Set<Position> bottoms(Lowered lowered) {
    var bottoms = new HashMap<Position, Long>();
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().filter(part -> part.tag().compareTo("t7") >= 0).isPresent()) {
            bottoms.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min);
          }
        });
    return bottoms.entrySet().stream()
        .map(column -> new Position(column.getKey().x(), column.getValue(), column.getKey().z()))
        .collect(Collectors.toSet());
  }

  @Test
  void countsTheCellsThatJoinAClimbInTheClearHeight() {
    for (String type : List.of("std_piers", "std_beam")) {
      BridgeSite site = BridgeSite.straight(type, 14);
      site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(14, 66, 0)));
      BridgeDesign design = site.design();
      TypeLayout layout = TypeLayout.lay(design.type(), design.over(Ground.level(40)));
      var lowered = (Lowered) design.problem().lower(layout.forms());
      Set<Position> bottoms = bottoms(lowered);
      // Water as far under each column as still is too near it.
      for (Position at : bottoms) {
        site.blocks.put(new Position(at.x(), at.y() - 6, at.z()), "minecraft:water");
      }

      CheckRequest request = request(design, layout, lowered);

      assertEquals(
          bottoms.stream()
              .map(at -> new Position(at.x(), at.y() - 6, at.z()))
              .collect(Collectors.toSet()),
          request.water().getFirst().cells(),
          type);
      assertEquals(
          bottoms,
          design.asked().lowest().entrySet().stream()
              .map(at -> new Position(at.getKey().x(), at.getValue(), at.getKey().z()))
              .collect(Collectors.toSet()),
          type);
    }
  }

  @Test
  void handsTheCheckTheBoxesTheBearingBlocksAndEveryStation() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    var kept = new Box(new Position(5, 50, -5), new Position(6, 51, -4));
    var held = new Box(new Position(9, 50, -5), new Position(9, 51, -4));
    site.bridge.put("keep", List.of(kept));
    site.protections.add(held);

    CheckRequest request = asked(site);

    assertEquals(List.of(kept), request.keepOut().keep());
    assertEquals(List.of(held), request.keepOut().protections());
    assertEquals(41, request.deckColumns().size());
    assertTrue(request.deckColumns().contains(new Position(40, 64, 0)));
    assertTrue(request.world().natural().test("minecraft:dirt"));
    assertFalse(request.world().bears().test("minecraft:dirt"));
    assertTrue(request.world().bears().test("minecraft:stone"));
  }

  @Test
  void declaresTheColumnsOfTheLineAndNotTheSite() {
    BridgeSite site = BridgeSite.straight("std_bents", 40);

    assertEquals(new Box(new Position(-3, 0, -3), new Position(43, 72, 3)), asked(site).declared());
  }

  @Test
  void cutsTheDeclaredBoxAtTheSiteAndAtTheBottomOfTheWorld() {
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    site.bounds = new Box(new Position(-1, -100, -2), new Position(41, 68, 2));

    assertEquals(
        new Box(new Position(-1, -64, -2), new Position(41, 68, 2)), site.design().declared());
  }

  @Test
  void looksForWaterUnderACarriedDeckItself() {
    BridgeSite site = carrying(20, 60);
    site.blocks.put(new Position(30, 60, 0), "minecraft:water");

    assertTrue(asked(site).water().getFirst().cells().contains(new Position(30, 60, 0)));
  }

  @Test
  void measuresTheClearHeightOverWaterFromTheDeckAndNotFromACap() {
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    site.bridge.put("width", 5L);
    // The first block below the clear height under the deck, which is within it under a cap.
    for (long x = 0; x <= 40; x++) {
      site.blocks.put(new Position(x, 57, 0), "minecraft:water");
    }

    assertEquals(
        List.of(), asked(site).water().stream().flatMap(water -> water.cells().stream()).toList());
  }

  @Test
  void givesTheWaterWithinTheClearHeightUnderTheDeck() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.blocks.put(new Position(10, 60, 0), "minecraft:water");
    site.blocks.put(new Position(20, 50, 0), "minecraft:water");
    site.blocks.put(new Position(30, 61, 0), "minecraft:seagrass");
    // The last block of the clear height, and the first below it.
    site.blocks.put(new Position(35, 58, 0), "minecraft:water");
    site.blocks.put(new Position(36, 57, 0), "minecraft:water");

    List<CheckClearance> water = asked(site).water();

    assertEquals(6, water.getFirst().clear());
    assertEquals(
        Set.of(new Position(10, 60, 0), new Position(30, 61, 0), new Position(35, 58, 0)),
        water.getFirst().cells());
  }
}
