package urban_infrastructure.studio;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/// What the Inspector reads of a solved file besides its drawing: the digest of the kit it was
/// solved with, the stations its line covers and what became of each support. `docs/formats.md`
/// gives the layout. The records are what fixtures have in place of a drawing.
///
/// @param kit the digest of the kit's file, in hexadecimal, empty when the file records none
/// @param line what the solve laid along its line, empty for a structure without one
record SolvedRecords(Optional<String> kit, Optional<Line> line) {
  /// A support that stands where it was wanted.
  static final int STANDS = 0;

  /// A support that was left out.
  static final int LEFT_OUT = 2;

  private static final int DIGEST = 32;

  /// @param first the first station that the structure covers
  /// @param last the last one
  record Line(int first, int last, List<Support> supports) {}

  /// What became of one support, or of one place of fixtures.
  ///
  /// @param entry its place among the type's `supports`, and for fixtures 0 for a place and 1 for a
  ///   run between two parts
  /// @param station the station where it was wanted
  /// @param outcome 0 for one that stands, 1 for moved, 2 for left out
  /// @param reason why it was moved or left out, empty for one that stands
  record Support(int entry, int station, int outcome, String reason) {}

  /// @param saved a solved file as Studio's site has it, the Engine's envelope included
  /// @throws DrawingFile.Unreadable for a file that is damaged or of another version
  static SolvedRecords read(byte[] saved) throws DrawingFile.Unreadable {
    ByteBuffer data = DrawingFile.checked(saved);
    try {
      data.getInt();
      token(data);
      skip(data, DIGEST);
      Optional<String> kit = inputs(data);
      if (data.get() == 1) skip(data, 2 * Integer.BYTES);
      List<String> names = tables(data);
      Optional<Line> line = data.get() == 1 ? Optional.of(line(data, names)) : Optional.empty();
      return new SolvedRecords(kit, line);
    } catch (BufferUnderflowException | IllegalArgumentException | IndexOutOfBoundsException e) {
      throw new DrawingFile.Unreadable("is damaged.");
    }
  }

  /// The inputs, of which the kit's digest is the one that Studio can compare: it is that of the
  /// kit file's bytes, while those of elements are of what the Engine read of them.
  private static Optional<String> inputs(ByteBuffer data) {
    Optional<String> kit = Optional.empty();
    for (int i = count(data); i > 0; i--) {
      String member = token(data);
      data.getInt();
      var digest = new byte[DIGEST];
      data.get(digest);
      if (member.equals("kit")) kit = Optional.of(HexFormat.of().formatHex(digest));
    }
    return kit;
  }

  /// Passes the block states and the parts, and gives the names.
  private static List<String> tables(ByteBuffer data) {
    var names = new ArrayList<String>();
    for (int i = count(data); i > 0; i--) {
      names.add(token(data));
    }
    for (int i = count(data); i > 0; i--) {
      token(data);
      for (int property = count(data); property > 0; property--) {
        token(data);
        token(data);
      }
    }
    for (int i = count(data); i > 0; i--) {
      data.get();
      token(data);
      data.getInt();
    }
    return names;
  }

  private static Line line(ByteBuffer data, List<String> names) {
    data.getInt();
    int corners = count(data);
    skip(data, (long) corners * 3 * Integer.BYTES);
    data.getInt();
    int first = data.getInt();
    int last = data.getInt();
    keys(data);
    slots(data);
    braces(data);
    var supports = new ArrayList<Support>();
    for (int i = count(data); i > 0; i--) {
      int entry = data.getInt();
      names.get(data.getInt());
      int station = data.getInt();
      data.get();
      int outcome = data.get();
      String reason = outcome == STANDS ? "" : token(data);
      if (outcome != LEFT_OUT) skip(data, 6L * Integer.BYTES);
      supports.add(new Support(entry, station, outcome, reason));
    }
    return new Line(first, last, List.copyOf(supports));
  }

  private static void keys(ByteBuffer data) {
    for (int i = count(data); i > 0; i--) {
      data.getInt();
      // Across, up, to up, the part and the name of each section.
      skip(data, (long) count(data) * 5 * Integer.BYTES);
    }
  }

  private static void slots(ByteBuffer data) {
    for (int i = count(data); i > 0; i--) {
      // The name, across, up, every and what it follows.
      skip(data, 5L * Integer.BYTES);
      // A station, a position and a facing.
      skip(data, (long) count(data) * (4 * Integer.BYTES + 1));
    }
  }

  private static void braces(ByteBuffer data) {
    for (int i = count(data); i > 0; i--) {
      // Both ends, the step, the spacing, the start and the parts of the four slopes.
      skip(data, 13L * Integer.BYTES);
      if (data.get() == 1) skip(data, 4L * Integer.BYTES);
    }
  }

  /// A count of entries, each of which takes a byte at least.
  private static int count(ByteBuffer data) {
    int count = data.getInt();
    if (count < 0 || count > data.remaining()) throw new BufferUnderflowException();
    return count;
  }

  private static void skip(ByteBuffer data, long bytes) {
    if (bytes > data.remaining()) throw new BufferUnderflowException();
    data.position(data.position() + (int) bytes);
  }

  private static String token(ByteBuffer data) {
    var bytes = new byte[data.get() & 0xff];
    data.get(bytes);
    return new String(bytes, StandardCharsets.US_ASCII);
  }
}
