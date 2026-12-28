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
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// What a solved culvert, lock and weir give Studio to draw, each on the site of its own tests.
final class WaterDrawingTest {
  private static SolvedDrawing drawn(Solution solution) {
    return DrawnSolve.of(solution.data());
  }

  private static List<OptionalLong> track(SolvedDrawing drawing, String kind) {
    return drawing.tracks().stream()
        .filter(track -> track.kind().equals(kind))
        .findFirst()
        .orElseThrow()
        .heights();
  }

  private static List<Long> known(List<OptionalLong> heights) {
    return heights.stream().map(height -> height.orElseThrow()).toList();
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  @Test
  void aCulvertDrawsItsFloorAndTheWaterThroughIt() {
    SolvedDrawing drawing = drawn(CulvertSite.straight().solved());

    assertEquals(11, drawing.stations().size());
    assertEquals(List.of(), drawing.marks());
    assertEquals(
        List.of(61L, 61L, 61L, 61L, 61L, 61L, 61L, 61L, 61L, 61L, 61L),
        known(track(drawing, "invert")));
    assertEquals(
        List.of(63L, 63L, 63L, 63L, 63L, 63L, 63L, 63L, 63L, 63L, 63L),
        known(track(drawing, "water")));
  }

  @Test
  void theFloorOfACulvertFallsWithItsBed() {
    var site = new CulvertSite();
    site.path(at(0, 63, 0), at(10, 63, 0));
    site.channel(-20, 4, -1, 1, 61, 63);
    site.channel(5, 40, -1, 1, 60, 62);

    List<Long> floors = known(track(drawn(site.solved()), "invert"));

    assertEquals(61, floors.getFirst());
    assertEquals(60, floors.getLast());
    for (int station = 1; station < floors.size(); station++) {
      assertTrue(floors.get(station) <= floors.get(station - 1), floors.toString());
    }
  }

  @Test
  void aCulvertDrawsWhatItDigsInItsChannelAsAnOpening() {
    var site = CulvertSite.straight().body(at(-20, 63, 0), at(40, 63, 0), 3, 63, 2);

    SolvedDrawing drawing = drawn(site.solved());

    // The water column over the floor in the middle of the pipe.
    assertTrue(
        drawing.lines().stream()
            .filter(line -> line.kind().equals("opening"))
            .anyMatch(line -> holds(line.positions(), at(5, 62, 0))),
        drawing.lines().toString());
  }

  private static boolean holds(List<Position> box, Position at) {
    Position low = box.getFirst();
    Position high = box.getLast();
    return low.x() <= at.x()
        && at.x() < high.x()
        && low.y() <= at.y()
        && at.y() < high.y()
        && low.z() <= at.z()
        && at.z() < high.z();
  }

  @Test
  void aLockAlongZDrawsItsFloorAndWaterAtTheSameStations() {
    var site = LockSite.straight();
    site.lock.put("path", List.of(at(0, 64, 0), at(0, 64, 10)));
    site.channels.put(
        "head_water", new LockSite.Channel(List.of(at(0, 0, -20), at(0, 0, -1)), 3, 64, 2, false));
    site.channels.put(
        "tail_water", new LockSite.Channel(List.of(at(0, 0, 11), at(0, 0, 30)), 3, 60, 2, false));
    site.ground = (_, z) -> z <= 0 ? 64 : Math.max(60, 64 - z);

    SolvedDrawing drawing = drawn(site.solved());

    assertEquals(
        List.of(62L, 58L, 58L, 58L, 58L, 58L, 58L, 58L, 58L, 58L, 58L),
        known(track(drawing, "invert")));
    assertEquals(
        List.of(64L, 60L, 60L, 60L, 60L, 60L, 60L, 60L, 60L, 60L, 60L),
        known(track(drawing, "water")));
  }

  @Test
  void aLockDrawsItsSillsFloorAndWater() {
    SolvedDrawing drawing = drawn(LockSite.straight().solved());

    assertEquals(11, drawing.stations().size());
    assertEquals(
        List.of(62L, 58L, 58L, 58L, 58L, 58L, 58L, 58L, 58L, 58L, 58L),
        known(track(drawing, "invert")));
    assertEquals(
        List.of(64L, 60L, 60L, 60L, 60L, 60L, 60L, 60L, 60L, 60L, 60L),
        known(track(drawing, "water")));
    assertFalse(drawing.lines().isEmpty(), "the lock asks Earthworks for openings");
  }

  @Test
  void aSlantedLockDrawsAHeightForEachStationOfItsPath() {
    var site = LockSite.straight();
    site.lock.put("path", List.of(at(0, 64, 0), at(10, 64, 3)));
    site.channels.put(
        "tail_water", new LockSite.Channel(List.of(at(11, 0, 3), at(30, 0, 3)), 3, 60, 2, true));
    site.dig();

    SolvedDrawing drawing = drawn(site.solved());

    assertEquals(at(0, 0, 0), drawing.stations().getFirst());
    assertEquals(at(10, 0, 3), drawing.stations().getLast());
    List<Long> water = known(track(drawing, "water"));
    assertEquals(64, water.getFirst());
    assertEquals(60, water.getLast());
    assertEquals(62, known(track(drawing, "invert")).getFirst());
    assertEquals(58, known(track(drawing, "invert")).getLast());
  }

  @Test
  void aWeirDrawsItsCrestAndTheWaterOfBothSides() {
    SolvedDrawing drawing = drawn(WeirSite.straight().solved());

    assertEquals(7, drawing.stations().size());
    List<OptionalLong> sills = track(drawing, "invert");
    assertEquals(OptionalLong.of(63), sills.getFirst());
    assertTrue(sills.stream().skip(1).allMatch(OptionalLong::isEmpty), sills.toString());
    assertEquals(List.of(64L, 64L, 60L, 60L, 60L, 60L, 60L), known(track(drawing, "water")));
  }

  @Test
  void aSlantedWeirDrawsItsWaterGoingDown() {
    var site = new WeirSite();
    site.channels.put(
        "head_water", new LockSite.Channel(List.of(at(-20, 0, 0), at(-1, 0, 0)), 5, 64, 2, false));
    site.channels.put(
        "tail_water", new LockSite.Channel(List.of(at(6, 0, 3), at(26, 0, 3)), 5, 60, 2, false));
    site.types = "\nweir_type drawn { clear_width = 3 crest = 1 }\n";
    site.weir.put("type", "drawn");
    site.weir.put("path", List.of(at(0, 64, 0), at(6, 60, 3)));
    site.weir.put("upper", "head_water");
    site.weir.put("lower", "tail_water");
    site.ground = (x, _) -> x <= 0 ? 64 : Math.max(60, 64 - x);

    SolvedDrawing drawing = drawn(site.solved());

    assertEquals(10, drawing.stations().size());
    assertEquals(
        List.of(64L, 64L, 64L, 61L, 61L, 61L, 61L, 61L, 61L, 60L), known(track(drawing, "water")));
    List<OptionalLong> floors = track(drawing, "invert");
    assertEquals(OptionalLong.of(63), floors.getFirst());
    assertEquals(OptionalLong.of(60), floors.get(8));
  }

  @Test
  void writesTheCulvertThatStudiosTestsDraw() throws IOException {
    assertPinned("culvert", CulvertSite.straight().solved());
  }

  @Test
  void writesTheLockThatStudiosTestsDraw() throws IOException {
    assertPinned("lock", LockSite.straight().solved());
  }

  @Test
  void writesTheWeirThatStudiosTestsDraw() throws IOException {
    assertPinned("weir", WeirSite.straight().solved());
  }

  private static void assertPinned(String kind, Solution solution) throws IOException {
    ByteBuffer data = solution.data().duplicate();
    var written = new byte[data.remaining()];
    data.get(written);
    String solved = HexFormat.of().formatHex(written);
    System.out.println("HEX " + kind + " " + solved);

    String pinned = Files.readString(Path.of("tests/formats/aeui-v5-" + kind + ".hex"));
    assertEquals(pinned.replaceAll("\\s", ""), solved);
  }
}
