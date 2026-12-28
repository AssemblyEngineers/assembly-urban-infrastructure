package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Wall;

/// What a solved wall gives Studio to draw, on the site of the bridge tests.
final class WallDrawingTest {
  /// A retaining wall along x at z 0 from x 0 to 16, on level rock up to y 40. Its front is toward
  /// high z.
  private static BridgeSite wall() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(16, 40, 0)));
    site.bridge.put("type", "std_retaining");
    return site;
  }

  /// A retaining wall from x 0 to 40 that holds ground rising toward its far end.
  private static BridgeSite shown() {
    var site = wall();
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(40, 40, 0)));
    site.ground = (x, z) -> z < 0 ? 44 + Math.floorDiv(x, 10) : 40;
    return site;
  }

  private static SolvedDrawing drawn(BridgeSite site) {
    var solver = new StructureSolver(Wall.KIND, WallStructure::read);
    return switch (solver.solve(site.problem(), null)) {
      case Solution solution -> DrawnSolve.of(solution.data());
      case Object stopped -> throw new AssertionError(stopped.toString());
    };
  }

  private static List<OptionalLong> heights(SolvedDrawing drawing, String kind) {
    return drawing.tracks().stream()
        .filter(track -> track.kind().equals(kind))
        .findFirst()
        .orElseThrow()
        .heights();
  }

  private static List<OptionalLong> level(SolvedDrawing drawing, long height) {
    return drawing.stations().stream().map(_ -> OptionalLong.of(height)).toList();
  }

  private static List<SolvedDrawing.Line> faces(SolvedDrawing drawing) {
    return drawing.lines().stream().filter(line -> line.kind().equals("face")).toList();
  }

  @Test
  void aWallOnLevelGroundDrawsItsTopFootingGroundAndFaces() {
    SolvedDrawing drawing = drawn(wall());

    assertEquals(0, drawing.first());
    assertEquals(17, drawing.stations().size());
    // Three courses into the ground and up to it, and the coping on them.
    assertEquals(level(drawing, 41), heights(drawing, "wall_top"));
    assertEquals(level(drawing, 38), heights(drawing, "footing"));
    assertEquals(level(drawing, 40), heights(drawing, "ground_front"));
    assertEquals(level(drawing, 40), heights(drawing, "ground_back"));
    // Along the back, on top of the ground that the wall holds.
    assertFalse(faces(drawing).isEmpty());
    for (SolvedDrawing.Line face : faces(drawing)) {
      for (Position at : face.positions()) {
        assertTrue(at.y() == 41, face.toString());
      }
    }
    assertEquals(List.of(), drawing.marks());
    assertEquals(List.of(), drawing.bands());
  }

  @Test
  void aClimbingSlantedWallKeepsItsHeightsAtItsStations() {
    BridgeSite site = wall();
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(24, 40, 9)));
    site.bridge.put("max_step", 2L);
    site.ground = (x, _) -> 40 + Math.floorDiv(x, 4);

    SolvedDrawing drawing = drawn(site);

    List<OptionalLong> tops = heights(drawing, "wall_top");
    List<OptionalLong> feet = heights(drawing, "footing");
    assertEquals(drawing.stations().size(), tops.size());
    assertTrue(tops.getLast().orElseThrow() >= tops.getFirst().orElseThrow() + 4, tops.toString());
    for (int i = 0; i < tops.size(); i++) {
      long x = drawing.stations().get(i).x();
      long ground = 40 + Math.floorDiv(x, 4);
      assertTrue(feet.get(i).orElseThrow() < ground, "station " + i + ": " + feet);
      assertTrue(tops.get(i).orElseThrow() > feet.get(i).orElseThrow() + 2, "station " + i);
      // The ground beside the column of the station, which the line's slant may take a column over.
      assertTrue(
          Math.abs(heights(drawing, "ground_back").get(i).orElseThrow() - ground) <= 1,
          "station " + i + ": " + heights(drawing, "ground_back"));
    }
    assertFalse(faces(drawing).isEmpty());
  }

  @Test
  void theGroundOfAStationIsTheHighestOfTheColumnsBesideIt() {
    BridgeSite site = wall();
    site.bridge.put("path", List.of(new Position(0, 40, 0), new Position(16, 40, 16)));
    site.bridge.put("max_step", 2L);
    // Behind a line on the diagonal, the two columns of a station stand one block apart.
    site.ground = (x, z) -> 40 + (int) Math.floorMod(x + z, 2L);

    SolvedDrawing drawing = drawn(site);

    assertTrue(
        heights(drawing, "ground_back").contains(OptionalLong.of(41)),
        heights(drawing, "ground_back").toString());
  }

  @Test
  void theGroundBehindIsThatBehindTheWallsThickness() {
    BridgeSite site = wall();
    site.types += "wall_type thick { part = wall thick = 3 }\n";
    site.bridge.put("type", "thick");
    // The ground steps up four blocks, just behind the back of the wall.
    site.ground = (_, z) -> z <= -3 ? 44 : 40;

    SolvedDrawing drawing = drawn(site);

    assertEquals(OptionalLong.of(44), heights(drawing, "ground_back").get(8));
  }

  @Test
  void aWallAtTheEdgeOfTheSiteSolvesWithTheGroundPastItNotKnown() {
    BridgeSite site = wall();
    site.types += "wall_type thin { part = wall }\n";
    site.bridge.put("type", "thin");
    site.bridge.put("top", 1);
    site.bridge.put("faces", 1);
    List<OptionalLong> back = heights(drawn(site), "ground_back");
    site.bounds = new Box(new Position(0, 0, -20), new Position(20, 127, 0));

    SolvedDrawing drawing = drawn(site);

    assertEquals(level(drawing, 40), heights(drawing, "wall_top"));
    assertTrue(heights(drawing, "ground_front").stream().allMatch(OptionalLong::isEmpty));
    assertEquals(back, heights(drawing, "ground_back"));
    assertTrue(back.contains(OptionalLong.of(40)), back.toString());
  }

  @Test
  void theFootingIsOfTheWallAndNotOfAPierThatStandsBeforeIt() {
    BridgeSite site = wall();
    site.types +=
        "wall_type buttressed { part = wall supports = [{ part = pier every = 8 side = right"
            + " across = 2 }] }\n";
    site.bridge.put("type", "buttressed");
    site.bridge.put("top_height", 3L);
    // Before the wall the ground is lower, so a pier there goes down farther than the wall does.
    site.ground = (_, z) -> z >= 2 ? 34 : 40;

    SolvedDrawing drawing = drawn(site);

    for (OptionalLong foot : heights(drawing, "footing")) {
      assertTrue(foot.orElseThrow() >= 39, heights(drawing, "footing").toString());
    }
  }

  @Test
  void theGroundOfASideThatTheWallDoesNotHoldIsNotKnown() {
    BridgeSite site = wall();
    site.bridge.put("path", List.of(new Position(0, 43, 0), new Position(16, 43, 0)));
    site.bridge.put("top", 1);
    // With no footing, nothing of the wall is laid in front of it.
    site.types += "wall_type thin { part = wall }\n";
    site.bridge.put("type", "thin");

    SolvedDrawing drawing = drawn(site);

    assertEquals(level(drawing, 43), heights(drawing, "wall_top"));
    // A top that is set from the line asks nothing of the ground in front.
    List<OptionalLong> front = heights(drawing, "ground_front");
    assertEquals(OptionalLong.empty(), front.get(8), front.toString());
  }

  @Test
  void writesTheFileThatStudiosTestsDraw() throws IOException {
    var solver = new StructureSolver(Wall.KIND, WallStructure::read);
    ByteBuffer data = ((Solution) solver.solve(shown().problem(), null)).data().duplicate();
    var written = new byte[data.remaining()];
    data.get(written);
    String solved = HexFormat.of().formatHex(written);
    System.out.println("HEX " + solved);

    String pinned = Files.readString(Path.of("tests/formats/aeui-v5-wall.hex"));
    assertEquals(pinned.replaceAll("\\s", ""), solved);
  }
}
