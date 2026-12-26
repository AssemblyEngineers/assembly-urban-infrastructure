package urban_infrastructure.studio;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.CRC32;

/// The solved files of `tests/formats` as a site has them.
final class SolvedFiles {
  private SolvedFiles() {}

  static byte[] payload(String name) {
    try {
      String hex = Files.readString(Path.of("tests/formats/" + name + ".hex"));
      return HexFormat.of().parseHex(hex.replaceAll("\\s", ""));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /// A payload in the envelope that the Engine writes around it.
  static byte[] saved(byte[] payload) {
    return saved(payload, 2);
  }

  /// A payload in an envelope whose context takes as many bytes as given.
  static byte[] saved(byte[] payload, int length) {
    var file = new ByteArrayOutputStream();
    file.writeBytes("AEJOBDAT".getBytes(StandardCharsets.US_ASCII));
    file.write(1);
    var context = new byte[length];
    file.writeBytes(ByteBuffer.allocate(4).putInt(context.length).array());
    file.writeBytes(context);
    file.writeBytes(payload);
    return file.toByteArray();
  }

  /// The payload as it would be for a structure with nothing to draw: its drawing section empty.
  static byte[] withoutDrawing(byte[] payload) {
    int end = payload.length - 2 * Integer.BYTES;
    int section = ByteBuffer.wrap(payload).getInt(end);
    var bare = new byte[payload.length - section];
    System.arraycopy(payload, 0, bare, 0, end - section);
    return sealed(bare);
  }

  /// One place of fixtures, or one run between two places.
  ///
  /// @param entry 0 for a place, 1 for a run
  /// @param reason why it is left out, or null for one that stands
  /// @param side 0 under the line, 1 to its left, 2 to its right
  record Spot(int entry, int station, String reason, int side) {
    Spot(int entry, int station, String reason) {
      this(entry, station, reason, 0);
    }
  }

  /// The payload of fixtures on a straight line, as `docs/formats.md` lays it out, with no drawing.
  /// It was solved with a kit of the given digest.
  static byte[] fixtures(byte[] kit, List<Spot> spots) {
    try {
      var bytes = new ByteArrayOutputStream();
      var data = new DataOutputStream(bytes);
      data.writeBytes("AEUI");
      data.writeByte(5);
      data.writeInt(1);
      token(data, "fixtures");
      data.write(new byte[32]);
      data.writeInt(1);
      token(data, "kit");
      data.writeInt(0);
      data.write(kit);
      data.writeByte(0);
      // One name, no block states and no parts.
      data.writeInt(1);
      token(data, "lamp");
      data.writeInt(0);
      data.writeInt(0);
      data.writeByte(1);
      line(data, spots);
      // No cells, no carried boxes and no drawing, then the room for the checksum.
      data.writeInt(0);
      data.writeInt(0);
      data.writeInt(0);
      data.writeInt(0);
      return sealed(bytes.toByteArray());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void line(DataOutputStream data, List<Spot> spots) throws IOException {
    for (int value : new int[] {64, 2, 0, 0, 0, 99, 0, 0, 100, 0, 99}) {
      data.writeInt(value);
    }
    // One key with no section, no slots and no braces.
    for (int value : new int[] {1, 0, 0, 0, 0}) {
      data.writeInt(value);
    }
    data.writeInt(spots.size());
    for (Spot spot : spots) {
      data.writeInt(spot.entry());
      data.writeInt(0);
      data.writeInt(spot.station());
      data.writeByte(spot.side());
      data.writeByte(spot.reason() == null ? 0 : 2);
      if (spot.reason() != null) {
        token(data, spot.reason());
      } else {
        data.write(new byte[6 * Integer.BYTES]);
      }
    }
    // Nothing said of lanes.
    data.writeByte(0);
  }

  private static void token(DataOutputStream data, String text) throws IOException {
    data.writeByte(text.length());
    data.writeBytes(text);
  }

  /// Replaces the checksum by the right one, so that a test reaches what a change broke.
  static byte[] sealed(byte[] payload) {
    var checksum = new CRC32();
    checksum.update(payload, 0, payload.length - 4);
    ByteBuffer.wrap(payload).putInt(payload.length - 4, (int) checksum.getValue());
    return payload;
  }
}
