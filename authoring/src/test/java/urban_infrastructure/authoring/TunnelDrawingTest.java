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
import java.util.Map;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Conduit;
import urban_infrastructure.Tunnel;

/// What a solved tunnel and a solved conduit give Studio to draw.
final class TunnelDrawingTest {
  /// A bored tunnel 5 wide from x 0 to 40, level at y 64 under rock to y 90, so its roof is at y
  /// 73.
  private static BridgeSite tunnel() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", "std_bored");
    site.ground = (_, _) -> 90;
    return site;
  }

  /// A sewer from x 0 to 60 under level ground at y 75, with two shafts.
  private static BridgeSite sewer() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(60, 64, 0)));
    site.bridge.put("type", "std_sewer");
    // A size of its own, so that no kit section is drawn.
    site.bridge.put("clear_width", 3L);
    site.bridge.put("shafts", List.of(8L, 40L));
    site.ground = (_, _) -> 75;
    return site;
  }

  /// A guarded tunnel of 61 blocks, its portals at x 5 and 55, with little over it from x 28 to 32.
  private static BridgeSite shown() {
    var site = tunnel();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(60, 64, 0)));
    site.bridge.put("min_cover", 4L);
    // The choice `bore`, by its index.
    site.bridge.put("guard", 0);
    site.ground = (x, _) -> x < 5 || x > 55 ? 64 : x >= 28 && x <= 32 ? 77 : 90;
    return site;
  }

  /// The sewer with a branch off its middle, and with little over it from x 16 to 20.
  private static BridgeSite branched() {
    var site = sewer();
    site.bridge.put("min_cover", 3L);
    site.ground = (x, _) -> x >= 16 && x <= 20 ? 71 : 75;
    site.peers.put(
        "branch",
        Map.of(
            "path",
            List.of(new Position(30, 64, 2), new Position(30, 64, 30)),
            "type",
            "std_sewer"));
    return site;
  }

  private static SolvedDrawing drawn(BridgeSite site) {
    var solver =
        site.bridge.get("type").equals("std_sewer")
            ? new StructureSolver(Conduit.KIND, ConduitStructure::read)
            : new StructureSolver(Tunnel.KIND, TunnelStructure::read);
    return switch (solver.solve(site.problem(), null)) {
      case Solution solution -> DrawnSolve.of(solution.data());
      case Object stopped -> throw new AssertionError(stopped.toString());
    };
  }

  private static OptionalLong height(SolvedDrawing drawing, String kind, int station) {
    return drawing.tracks().stream()
        .filter(track -> track.kind().equals(kind))
        .findFirst()
        .orElseThrow()
        .heights()
        .get(station - drawing.first());
  }

  private static List<List<Position>> lines(SolvedDrawing drawing, String kind) {
    return drawing.lines().stream()
        .filter(line -> line.kind().equals(kind))
        .map(SolvedDrawing.Line::positions)
        .toList();
  }

  @Test
  void aLevelTunnelDrawsItsCoverClearSpacePortalsAndRibs() {
    BridgeSite site = tunnel();
    site.ground = (x, _) -> x < 5 || x > 35 ? 64 : 90;

    SolvedDrawing drawing = drawn(site);

    // The stations are those of the bore, from one portal to the other.
    assertEquals(5, drawing.first());
    assertEquals(31, drawing.stations().size());
    assertEquals(OptionalLong.of(73), height(drawing, "roof", 20));
    assertEquals(OptionalLong.of(90), height(drawing, "cover", 20));
    assertEquals(OptionalLong.of(65), height(drawing, "clear_bottom", 20));
    assertEquals(OptionalLong.of(71), height(drawing, "clear_top", 20));
    assertTrue(height(drawing, "cover_needed", 20).orElseThrow() > 73);
    assertEquals(2, lines(drawing, "portal").size(), drawing.lines().toString());
    assertEquals(
        List.of(5L, 35L), lines(drawing, "portal").stream().map(l -> l.getFirst().x()).toList());
    assertFalse(lines(drawing, "rib").isEmpty());
    assertFalse(lines(drawing, "opening").isEmpty());
    assertEquals(List.of(), lines(drawing, "shaft"));
    assertEquals(List.of(), lines(drawing, "junction"));
    assertEquals(List.of(), lines(drawing, "protection"));
    assertEquals(List.of(), drawing.marks());
  }

  @Test
  void aStationWithOnlyTheLeastCoverIsNotOverTheNeededHeight() {
    BridgeSite site = tunnel();
    site.bridge.put("min_cover", 4L);
    site.ground = (x, _) -> x >= 18 && x <= 22 ? 77 : 90;

    SolvedDrawing drawing = drawn(site);

    assertEquals(OptionalLong.of(77), height(drawing, "cover_needed", 20));
    assertEquals(OptionalLong.of(77), height(drawing, "cover", 20));
    assertEquals(OptionalLong.of(90), height(drawing, "cover", 30));
  }

  @Test
  void aClimbingSlantedTunnelKeepsItsHeightsAtItsStations() {
    BridgeSite site = tunnel();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 68, 24)));

    SolvedDrawing drawing = drawn(site);

    int last = drawing.stations().size() - 1;
    assertTrue(
        height(drawing, "roof", last).orElseThrow() > height(drawing, "roof", 0).orElseThrow());
    assertTrue(
        height(drawing, "clear_top", last).orElseThrow()
            > height(drawing, "clear_top", 0).orElseThrow());
    assertEquals(OptionalLong.of(90), height(drawing, "cover", last / 2));
    for (List<Position> rib : lines(drawing, "rib")) {
      Position low = rib.getFirst();
      assertTrue(drawing.stations().contains(new Position(low.x(), 0, low.z())), rib.toString());
      assertTrue(rib.getLast().y() > low.y(), rib.toString());
      // Each has its own height and not that of the ribs before it, which stand lower.
      assertTrue(rib.getLast().y() - low.y() <= 9, rib.toString());
    }
  }

  @Test
  void aGuardedBoreDrawsTheBoxOfItsProtection() {
    BridgeSite site = tunnel();
    // The choice `bore`, by its index.
    site.bridge.put("guard", 0);

    List<List<Position>> boxes = lines(drawn(site), "protection");

    assertEquals(1, boxes.size());
    assertEquals(0, boxes.getFirst().getFirst().x());
    assertEquals(41, boxes.getFirst().getLast().x());
  }

  @Test
  void aConduitDrawsItsShaftsAndNoPortal() {
    SolvedDrawing drawing = drawn(sewer());

    assertEquals(OptionalLong.of(75), height(drawing, "cover", 20));
    assertEquals(List.of(), lines(drawing, "portal"));
    assertEquals(
        List.of(8L, 40L), lines(drawing, "shaft").stream().map(l -> l.getFirst().x()).toList());
    assertEquals(List.of(), lines(drawing, "junction"));
    for (List<Position> shaft : lines(drawing, "shaft")) {
      assertTrue(shaft.getLast().y() > shaft.getFirst().y(), shaft.toString());
    }
  }

  @Test
  void theLineOfAWideShaftGoesUpItsMiddle() {
    BridgeSite site = sewer();
    site.types +=
        "tunnel_type wide { method = bored clear_width = 3 clear_height = 3 min_cover = 2"
            + " shaft_size = 3 lining = [{ part = invert where = floor },"
            + " { part = lining where = walls }, { part = lining where = roof }] }\n";
    site.bridge.put("type", "wide");

    var solver = new StructureSolver(Conduit.KIND, ConduitStructure::read);
    SolvedDrawing drawing = DrawnSolve.of(((Solution) solver.solve(site.problem(), null)).data());

    // The path is along z 0, and both shafts stand over it.
    assertEquals(
        List.of(0L, 0L), lines(drawing, "shaft").stream().map(l -> l.getFirst().z()).toList());
  }

  @Test
  void aClimbingSlantedConduitWithAPeerDrawsItsJunction() {
    BridgeSite site = sewer();
    site.bridge.put("path", List.of(new Position(0, 60, 0), new Position(60, 63, 20)));
    site.bridge.remove("shafts");
    site.peers.put(
        "branch",
        Map.of(
            "path",
            List.of(new Position(30, 61, 10), new Position(30, 61, 40)),
            "type",
            "std_sewer"));

    SolvedDrawing drawing = drawn(site);

    int last = drawing.stations().size() - 1;
    assertTrue(
        height(drawing, "roof", last).orElseThrow() > height(drawing, "roof", 0).orElseThrow());
    assertEquals(1, lines(drawing, "junction").size(), drawing.lines().toString());
  }

  /// The bytes of a solve, as hex.
  private static String solved(BridgeSite site) {
    var solver =
        site.bridge.get("type").equals("std_sewer")
            ? new StructureSolver(Conduit.KIND, ConduitStructure::read)
            : new StructureSolver(Tunnel.KIND, TunnelStructure::read);
    ByteBuffer data = ((Solution) solver.solve(site.problem(), null)).data().duplicate();
    var written = new byte[data.remaining()];
    data.get(written);
    return HexFormat.of().formatHex(written);
  }

  private static String pinned(String name) throws IOException {
    return Files.readString(Path.of("tests/formats/" + name + ".hex")).replaceAll("\\s", "");
  }

  @Test
  void writesTheFilesThatStudiosTestsDraw() throws IOException {
    assertEquals(pinned("aeui-v5-tunnel"), solved(shown()));
    assertEquals(pinned("aeui-v5-conduit"), solved(branched()));
  }
}
