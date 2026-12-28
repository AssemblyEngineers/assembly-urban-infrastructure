package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/// Holds Studio's reader to the example of `docs/formats.md`.
final class DrawingFileTest {
  private static final byte[] EXAMPLE = SolvedFiles.payload("aeui-v5");

  private static final String DAMAGED = "This solve cannot be drawn: its solved file is damaged.";

  private static Drawing drawn(byte[] saved) {
    try {
      return DrawingFile.read(saved).orElseThrow();
    } catch (DrawingFile.Unreadable unreadable) {
      throw new AssertionError(unreadable);
    }
  }

  private static Drawing example() {
    return drawn(SolvedFiles.saved(EXAMPLE));
  }

  private static String why(byte[] saved) {
    return assertThrows(DrawingFile.Unreadable.class, () -> DrawingFile.read(saved)).getMessage();
  }

  /// The example with other bytes where it first has these, counted from the drawing section, and
  /// the right checksum.
  private static byte[] changed(String found, int skipped, String bytes) {
    byte[] payload = EXAMPLE.clone();
    int length = ByteBuffer.wrap(payload).getInt(payload.length - 8);
    byte[] wanted = HexFormat.of().parseHex(found.replace(" ", ""));
    int at = payload.length - 8 - length;
    while (!Arrays.equals(payload, at, at + wanted.length, wanted, 0, wanted.length)) {
      at++;
    }
    byte[] other = HexFormat.of().parseHex(bytes.replace(" ", ""));
    System.arraycopy(other, 0, payload, at + skipped, other.length);
    return SolvedFiles.sealed(payload);
  }

  @Test
  void readsTheStationsTracksMarksBandsAndLinesOfTheExample() {
    Drawing drawing = example();

    assertEquals(4, drawing.first());
    assertEquals(34, drawing.last());
    assertEquals(new Drawing.Column(104, -20), drawing.column(4));
    assertEquals(new Drawing.Column(104, -14), drawing.column(34));

    assertEquals(OptionalInt.of(70), drawing.height("deck_top", 4));
    assertEquals(OptionalInt.of(68), drawing.height("soffit", 34));
    assertEquals(OptionalInt.of(61), drawing.height("ground", 12));
    assertEquals(OptionalInt.empty(), drawing.height("ground", 34));
    assertEquals(OptionalInt.empty(), drawing.height("cover", 4));

    assertEquals(
        List.of(
            new Drawing.Mark(6, 6, 106, -20, 0, 0, "", 59, 90),
            new Drawing.Mark(9, 10, 109, -17, 2, 1, "no_bearing", 58, 67),
            new Drawing.Mark(10, 10, 110, -22, 1, 0, "", 60, 67),
            new Drawing.Mark(22, 22, 114, -10, 1, 2, "over_road", 0, 0),
            new Drawing.Mark(22, 22, 110, -10, 2, 2, "over_road", 0, 0)),
        drawing.marks());
    assertEquals(
        List.of(
            new Drawing.Band("road", "lane", 20, 24, 60, 4, 7),
            new Drawing.Band("water", "", 12, 18, 61, 6, 6)),
        drawing.bands());
    assertEquals(
        List.of(
            List.of(new Drawing.Position(102, 68, -14), new Drawing.Position(107, 68, -14)),
            List.of(new Drawing.Position(105, 68, -22), new Drawing.Position(105, 68, -17))),
        drawing.lines("face"));
  }

  /// A letter of the kind's name is changed, so that the reader does not know it. The word that
  /// names the kind stands first in the section, in its table.
  @ParameterizedTest
  @CsvSource({
    "07737570706f7274, suppert, 0, 2, 2",
    "04726f6164, raid, 5, 1, 2",
    "0466616365, fade, 5, 2, 0"
  })
  void passesOverAKindItDoesNotKnow(String word, String unknown, int marks, int bands, int faces) {
    var name = HexFormat.of().formatHex(unknown.getBytes(StandardCharsets.US_ASCII));

    Drawing drawing = drawn(SolvedFiles.saved(changed(word, 1, name)));

    assertEquals(marks, drawing.marks().size());
    assertEquals(bands, drawing.bands().size());
    assertEquals(faces, drawing.lines("face").size());
  }

  @Test
  void readsNothingOfAFileThatIsCutShortAnywhere() {
    byte[] saved = SolvedFiles.saved(EXAMPLE);

    for (int length = 0; length < saved.length; length++) {
      byte[] cut = Arrays.copyOf(saved, length);
      assertThrows(DrawingFile.Unreadable.class, () -> DrawingFile.read(cut), "" + length);
    }
  }

  @Test
  void readsNothingOfAnotherMagicOrChecksum() {
    byte[] flipped = EXAMPLE.clone();
    flipped[100] ^= 1;
    byte[] magic = EXAMPLE.clone();
    magic[3] = 'X';

    assertEquals(DAMAGED, why(SolvedFiles.saved(flipped)));
    assertEquals(DAMAGED, why(SolvedFiles.saved(SolvedFiles.sealed(magic))));
    assertEquals(DAMAGED, why(EXAMPLE), "a payload without its envelope");
  }

  /// Version 6 differs only by a class of part, which the drawing section does not name.
  @Test
  void drawsAFileOfVersion6() {
    assertEquals(example(), drawn(SolvedFiles.saved(SolvedFiles.payload("aeui-v6"))));
  }

  @Test
  void saysWhetherAnotherVersionIsOlderOrNewer() {
    byte[] older = EXAMPLE.clone();
    older[4] = 4;
    byte[] newer = EXAMPLE.clone();
    newer[4] = 7;
    String old =
        "This solve cannot be drawn: its solved file is of an older version, so solve it again.";

    assertEquals(old, why(SolvedFiles.saved(SolvedFiles.sealed(older))));
    assertEquals(old, why(SolvedFiles.saved(SolvedFiles.payload("aeui-v4"))));
    assertEquals(
        "This solve cannot be drawn: its solved file is of a newer version than this extension"
            + " reads.",
        why(SolvedFiles.saved(SolvedFiles.sealed(newer))));
  }

  /// The row of the document that each change breaks is found by its own bytes.
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          00000004 0000001f          | 0  | ffffffff
          00000004 0000001f          | 4  | 00000020
          00000068 ffffffec          | 0  | 02000001
          00000003 00000000 0000007c | 0  | 00000011
          00000003 00000000 0000007c | 4  | 0000000a
          00000003 00000000 0000007c | 8  | 00000078
          00000046 00000046          | 0  | 00000800
          00000001 0000007c          | 0  | 00000000
          00000005 00000003 0000001e | 0  | 00010001
          00000006 00000006 0000006a | 0  | 00000003
          00000006 00000006 0000006a | 16 | 03
          00000006 00000006 0000006a | 17 | 03
          00000006 00000006 0000006a | 18 | 00000000
          0000003b 0000005a          | 4  | 0000003a
          00000007 00000014 00000018 | 0  | 0000000a
          00000007 00000014 00000018 | 8  | 00000013
          00000004 00000007          | 0  | 00001000
          00000002 00000066 fffffff2 | 0  | 00000001
          00000002 00000066 fffffff2 | 4  | 02000002
          """)
  void readsNothingOfASectionThatBreaksTheFormat(String found, int skipped, String bytes) {
    assertEquals(DAMAGED, why(SolvedFiles.saved(changed(found, skipped, bytes))));
  }

  @Test
  void readsNothingOfASectionWithAByteAfterItsLastList() {
    int length = ByteBuffer.wrap(EXAMPLE).getInt(EXAMPLE.length - 8);
    var longer = ByteBuffer.allocate(EXAMPLE.length + 1);
    longer.put(EXAMPLE, 0, EXAMPLE.length - 8).put((byte) 0).putInt(length + 1).putInt(0);

    assertEquals(DAMAGED, why(SolvedFiles.saved(SolvedFiles.sealed(longer.array()))));
  }

  @Test
  void readsNothingWhereAWordComesTwice() {
    var road = HexFormat.of().formatHex("road".getBytes(StandardCharsets.US_ASCII));

    assertEquals(DAMAGED, why(SolvedFiles.saved(changed("046c616e65", 1, road))));
  }
}
