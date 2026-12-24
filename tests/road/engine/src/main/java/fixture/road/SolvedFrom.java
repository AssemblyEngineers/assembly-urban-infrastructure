package fixture.road;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// What the road's `solved` member holds: a version byte, the digest of the road's own members and
/// the digest of its kit's bytes, which its formation was solved from, then the stretches that
/// stand on nothing. The formation is in Earthworks' format, which has room for none of these, so
/// the road keeps them beside it. The solver writes the file and the lowerer reads it.
///
/// After the digests comes the number of stretches, and for each its first and last station, the
/// number of its boxes and, for each box, x, y and z of its lowest cell and then of its highest.
/// Every number is a signed integer of four bytes, the highest byte first.
public final class SolvedFrom {
  /// The version of the file. A file of another version is solved again.
  public static final byte VERSION = 2;

  /// The version byte, two SHA-256 digests and the number of stretches.
  public static final int HEAD_BYTES = 69;

  /// The first and last station and the number of boxes of a stretch.
  public static final int STRETCH_BYTES = 12;

  /// The six coordinates of a box.
  public static final int BOX_BYTES = 24;

  private SolvedFrom() {}

  /// The spans a saved file gives the road, one for each box, or null when the file is not one that
  /// a solve of the road would write today.
  public static List<Form> spans(ByteBuffer saved, Element road) {
    if (saved.remaining() < HEAD_BYTES || saved.get() != VERSION) {
      return null;
    }
    if (!follows(saved, road.digest()) || !follows(saved, road.dataFileDigest(Engine.KIT))) {
      return null;
    }

    var spans = new ArrayList<Form>();
    int stretches = word(saved);
    for (int i = 0; i < stretches; i++) {
      if (!addStretch(saved, spans)) {
        return null;
      }
    }
    return stretches < 0 || saved.remaining() != 0 ? null : spans;
  }

  /// Which stretch it is, in the words of its span, which the Engine prints after its message.
  public static String label(int first, int last) {
    return first == last ? "station " + first : "stations " + first + " to " + last;
  }

  private static boolean addStretch(ByteBuffer saved, List<Form> spans) {
    if (saved.remaining() < STRETCH_BYTES) {
      return false;
    }
    int first = word(saved);
    int last = word(saved);
    int boxes = word(saved);
    if (first < 0 || last < first || boxes < 1 || boxes > saved.remaining() / BOX_BYTES) {
      return false;
    }

    String label = label(first, last);
    for (int i = 0; i < boxes; i++) {
      Position min = position(saved);
      Position max = position(saved);
      if (max.x() < min.x() || max.y() < min.y() || max.z() < min.z()) {
        return false;
      }
      spans.add(new Form.Span(new Box(min, max), label));
    }
    return true;
  }

  private static Position position(ByteBuffer saved) {
    int x = word(saved);
    int y = word(saved);
    return new Position(x, y, word(saved));
  }

  /// Reads a signed integer of four bytes, the highest first. The loader lists no `getInt`.
  private static int word(ByteBuffer saved) {
    int word = 0;
    for (int i = 0; i < 4; i++) {
      word = (word << 8) | (saved.get() & 255);
    }
    return word;
  }

  /// Reads a digest off the saved file and compares it byte by byte.
  private static boolean follows(ByteBuffer saved, ByteBuffer digest) {
    while (digest.remaining() > 0) {
      if (saved.get() != digest.get()) {
        return false;
      }
    }
    return true;
  }
}
