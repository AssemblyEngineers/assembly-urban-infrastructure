package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// What solved fixtures give Studio to draw, each on the site of the fixtures' own tests.
final class FixtureDrawingTest {
  private static SolvedDrawing drawn(FixtureSite site) {
    return DrawnSolve.of(site.solved().data());
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  private static SolvedDrawing.Line part(long x, long low, long high, long z) {
    return new SolvedDrawing.Line("fixture", List.of(at(x, low, z), at(x, high, z)));
  }

  private static FixtureSite masts() {
    FixtureSite site = FixtureSite.path(24);
    site.lamps.put("part", "mast");
    site.lamps.put("every", 12L);
    return site;
  }

  @Test
  void eachPartIsAnUprightLineFromItsLowestBlockToItsHighest() {
    SolvedDrawing drawing = drawn(masts());

    assertEquals(25, drawing.stations().size());
    assertEquals(List.of(), drawing.tracks());
    assertEquals(List.of(), drawing.marks());
    assertEquals(
        List.of(part(0, 41, 46, 0), part(12, 41, 46, 0), part(24, 41, 46, 0)), drawing.lines());
  }

  @Test
  void aPartOfOneBlockHasBothEndsInIt() {
    FixtureSite site = FixtureSite.path(24);
    site.lamps.put("every", 12L);

    assertEquals(
        List.of(part(0, 41, 41, 0), part(12, 41, 41, 0), part(24, 41, 41, 0)), drawn(site).lines());
  }

  @Test
  void thePartsOfASlantedClimbingPathStandAtItsStations() {
    FixtureSite site = masts();
    site.ground = (x, _) -> 40 + x / 4;
    site.lamps.put("path", List.of(at(0, 40, 0), at(24, 46, 18)));

    SolvedDrawing drawing = drawn(site);

    assertEquals(43, drawing.stations().size());
    assertEquals(
        List.of(at(0, 0, 0), at(14, 0, 10), at(21, 0, 15)),
        List.of(drawing.stations().get(0), drawing.stations().get(24), drawing.stations().get(36)));
    // The place at station 12 is skipped here, since it has nothing to stand on.
    assertEquals(
        List.of(part(0, 41, 46, 0), part(14, 44, 49, 10), part(21, 46, 51, 15)), drawing.lines());
  }

  @Test
  void aSkippedPlaceDrawsNothing() {
    FixtureSite site = masts();
    site.blocks.put(at(12, 43, 0), "minecraft:stone_bricks");

    assertEquals(List.of(part(0, 41, 46, 0), part(24, 41, 46, 0)), drawn(site).lines());
  }

  @Test
  void writesTheFixturesThatStudiosTestsDraw() throws IOException {
    ByteBuffer data = masts().solved().data().duplicate();
    var written = new byte[data.remaining()];
    data.get(written);
    String solved = HexFormat.of().formatHex(written);
    System.out.println("HEX fixtures " + solved);

    String pinned = Files.readString(Path.of("tests/formats/aeui-v5-fixtures.hex"));
    assertEquals(pinned.replaceAll("\\s", ""), solved);
  }
}
