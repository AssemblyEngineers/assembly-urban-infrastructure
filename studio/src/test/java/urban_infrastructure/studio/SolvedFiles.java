package urban_infrastructure.studio;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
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

  /// Replaces the checksum by the right one, so that a test reaches what a change broke.
  static byte[] sealed(byte[] payload) {
    var checksum = new CRC32();
    checksum.update(payload, 0, payload.length - 4);
    ByteBuffer.wrap(payload).putInt(payload.length - 4, (int) checksum.getValue());
    return payload;
  }
}
