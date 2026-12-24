package fixture.road;

import java.nio.ByteBuffer;
import org.assemblyengine.extension.api.Element;

/// What the road's formation was solved from, as the road's `solved` member holds it: a version
/// byte, the digest of the road's own members and the digest of its kit's bytes. The formation is
/// in Earthworks' format, which has room for neither, so the road keeps them beside it. The solver
/// writes the file and the lowerer compares it with today's road.
public final class SolvedFrom {
  /// The version of the file. A file of another version is solved again.
  public static final byte VERSION = 1;

  /// The version byte and two SHA-256 digests.
  public static final int BYTES = 65;

  private SolvedFrom() {}

  /// Whether a saved file is the one a solve of the road would write today.
  public static boolean matches(ByteBuffer saved, Element road) {
    if (saved.remaining() != BYTES || saved.get() != VERSION) {
      return false;
    }
    return follows(saved, road.digest()) && follows(saved, road.dataFileDigest(Engine.KIT));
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
