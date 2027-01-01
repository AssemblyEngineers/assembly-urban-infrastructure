package urban_infrastructure.studio;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// What the Inspector reads of a solved file besides its drawing: the digest of the kit it was
/// solved with, the stations its line covers, what became of each support and where the line has a
/// cap. `docs/formats.md` gives the layout. The records are what fixtures have in place of a
/// drawing.
///
/// @param kit the digest of the kit's file, in hexadecimal, empty when the file records none
/// @param line what the solve laid along its line, empty for a structure without one
record SolvedRecords(Optional<String> kit, Optional<Line> line) {
  /// A support that stands where it was wanted.
  static final int STANDS = 0;

  /// A support that was left out.
  static final int LEFT_OUT = 2;

  private static final int DIGEST = 32;

  /// The tag of a support's cap: `t`, then 600 less the support's entry, then `c`, and `x` in the
  /// key of an odd station.
  private static final Pattern CAP = Pattern.compile("t([0-9]{1,3})cx?");

  private static final int FIRST_CAP_RANK = 600;

  /// @param first the first station that the structure covers
  /// @param last the last one
  /// @param caps the stretches of the line that have a cap, in station order
  /// @param slots the names of the slots along the line, in the order of the file
  record Line(int first, int last, List<Support> supports, List<Cap> caps, List<String> slots) {}

  /// Stations in a row that have the cap of the supports of one entry.
  record Cap(int entry, int first, int last) {}

  /// What became of one support, or of one place of fixtures.
  ///
  /// @param entry its place among the type's `supports`, and for fixtures 0 for a place and 1 for a
  ///   run between two parts
  /// @param station the station where it was wanted
  /// @param side 0 under the line, 1 to its left, 2 to its right
  /// @param outcome 0 for one that stands, 1 for moved, 2 for left out
  /// @param reason why it was moved or left out, empty for one that stands
  /// @param covers how many stations it stands on, 0 for one that was left out
  /// @param from the first of them
  record Support(
      int entry, int station, int side, int outcome, String reason, int from, int covers) {}

  /// @param saved a solved file as Studio gives it to a module, the Engine's envelope included
  /// @throws DrawingFile.Unreadable for a file that is damaged or of another version
  static SolvedRecords read(byte[] saved) throws DrawingFile.Unreadable {
    ByteBuffer data = DrawingFile.checked(saved);
    try {
      data.getInt();
      token(data);
      skip(data, DIGEST);
      Optional<String> kit = inputs(data);
      if (data.get() == 1) skip(data, 2 * Integer.BYTES);
      Tables tables = tables(data);
      Optional<Line> line = data.get() == 1 ? Optional.of(line(data, tables)) : Optional.empty();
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

  /// The names, and the tag of each part.
  private record Tables(List<String> names, List<String> tags) {}

  /// Passes the block states, and gives the names and the tags of the parts.
  private static Tables tables(ByteBuffer data) {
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
    var tags = new ArrayList<String>();
    for (int i = count(data); i > 0; i--) {
      data.get();
      tags.add(token(data));
      data.getInt();
    }
    return new Tables(names, tags);
  }

  private static Line line(ByteBuffer data, Tables tables) {
    data.getInt();
    int corners = count(data);
    skip(data, (long) corners * 3 * Integer.BYTES);
    data.getInt();
    int first = data.getInt();
    int last = data.getInt();
    List<Cap> caps = keys(data, tables.tags(), last);
    List<String> slots = slots(data, tables.names());
    braces(data);
    var supports = new ArrayList<Support>();
    for (int i = count(data); i > 0; i--) {
      int entry = data.getInt();
      tables.names().get(data.getInt());
      int station = data.getInt();
      int side = data.get();
      int outcome = data.get();
      String reason = outcome == STANDS ? "" : token(data);
      int from = 0;
      int covers = 0;
      if (outcome != LEFT_OUT) {
        from = data.getInt();
        covers = data.getInt() - from + 1;
        skip(data, 4L * Integer.BYTES);
      }
      supports.add(new Support(entry, station, side, outcome, reason, from, covers));
    }
    return new Line(first, last, List.copyOf(supports), caps, slots);
  }

  /// Passes the keys, and gives where they have caps. The sections of a key lie from its station to
  /// the next key's, and those of the last key up to the structure's `last` station.
  private static List<Cap> keys(ByteBuffer data, List<String> tags, int last) {
    var open = new HashMap<Integer, Cap>();
    var caps = new ArrayList<Cap>();
    for (int i = count(data); i > 0; i--) {
      int station = data.getInt();
      var here = new HashSet<Integer>();
      for (int section = count(data); section > 0; section--) {
        // Across, up, to up, the part and the name.
        skip(data, 3L * Integer.BYTES);
        Matcher cap = CAP.matcher(tags.get(data.getInt()));
        if (cap.matches()) here.add(FIRST_CAP_RANK - Integer.parseInt(cap.group(1)));
        skip(data, Integer.BYTES);
      }
      for (var ended = open.entrySet().iterator(); ended.hasNext(); ) {
        var run = ended.next();
        if (here.contains(run.getKey())) continue;
        caps.add(new Cap(run.getKey(), run.getValue().first(), station - 1));
        ended.remove();
      }
      here.forEach(entry -> open.putIfAbsent(entry, new Cap(entry, station, station)));
    }
    // No later key ends a cap that runs to the last station.
    open.forEach((entry, run) -> caps.add(new Cap(entry, run.first(), last)));
    caps.sort(Comparator.comparingInt(Cap::first));
    return List.copyOf(caps);
  }

  /// Passes the slots, and gives their names.
  private static List<String> slots(ByteBuffer data, List<String> names) {
    var slots = new ArrayList<String>();
    for (int i = count(data); i > 0; i--) {
      slots.add(names.get(data.getInt()));
      // Across, up, every and what it follows.
      skip(data, 4L * Integer.BYTES);
      // A station, a position and a facing.
      skip(data, (long) count(data) * (4 * Integer.BYTES + 1));
    }
    return List.copyOf(slots);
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
