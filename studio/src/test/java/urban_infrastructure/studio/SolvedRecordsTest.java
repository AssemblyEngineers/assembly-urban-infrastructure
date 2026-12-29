package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/// The header and the support records of the solved files of `tests/formats`.
final class SolvedRecordsTest {
  @Test
  void readsTheKitsDigestTheStationsAndTheSupports() throws DrawingFile.Unreadable {
    var records = SolvedRecords.read(SolvedFiles.saved(SolvedFiles.payload("aeui-v5")));

    assertEquals(Optional.of("6".repeat(64)), records.kit());
    var line = records.line().orElseThrow();
    assertEquals(List.of(4, 34), List.of(line.first(), line.last()));
    assertEquals(
        List.of("", "no_bearing", "over_road", "over_road", ""),
        line.supports().stream().map(SolvedRecords.Support::reason).toList());
    assertEquals(
        List.of(0, 1, 2, 2, 0),
        line.supports().stream().map(SolvedRecords.Support::outcome).toList());
  }

  @Test
  void readsTheNamesOfTheSlotsInTheirOrder() throws DrawingFile.Unreadable {
    assertEquals(List.of("lamps", "signs"), slots("aeui-v5"));
    assertEquals(List.of("parapet_left", "parapet_right"), slots("aeui-v5-bridge"));
    assertEquals(List.of(), slots("aeui-v5-fixtures"));
  }

  private static List<String> slots(String name) throws DrawingFile.Unreadable {
    var records = SolvedRecords.read(SolvedFiles.saved(SolvedFiles.payload(name)));
    return records.line().orElseThrow().slots();
  }

  @Test
  void refusesAFileThatIsCutShort() {
    byte[] payload = SolvedFiles.payload("aeui-v5");
    byte[] cut = java.util.Arrays.copyOf(payload, 260);

    assertThrows(
        DrawingFile.Unreadable.class,
        () -> SolvedRecords.read(SolvedFiles.saved(SolvedFiles.sealed(cut))));
  }
}
