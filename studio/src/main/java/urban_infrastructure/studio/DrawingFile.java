package urban_infrastructure.studio;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.zip.CRC32;

/// Reads the drawing section of a solved file, and nothing else of it. The file may be stale, since
/// Studio draws the last solve of a structure that was changed. `docs/formats.md` gives the layout
/// and what is checked.
final class DrawingFile {
  /// The kinds of line that this module draws.
  private static final Set<String> LINES =
      Set.of("face", "opening", "protection", "portal", "rib", "shaft", "junction", "fixture");

  private static final byte[] ENVELOPE = "AEJOBDAT".getBytes(StandardCharsets.US_ASCII);
  private static final int MAGIC = 0x41455549;
  private static final int VERSION = 6;

  /// Differs from [#VERSION] in the classes of parts only, which the drawing does not use.
  private static final int WITHOUT_ENVELOPE = 5;

  private static final int UNKNOWN_HEIGHT = 0x80000000;
  private static final int NONE = -1;

  /// The limits of the format.
  private static final int MAX_ENTRIES = 65_536;

  private static final int MAX_STATIONS = 1_048_576;
  private static final int MAX_TRACKS = 16;
  private static final int MAX_BANDS = 4096;
  private static final int MAX_LINES = 4096;
  private static final int MAX_POSITIONS = 4096;
  private static final int MAX_COORDINATE = 33_554_432;
  private static final int MIN_HEIGHT = -2048;
  private static final int MAX_HEIGHT = 2047;
  private static final int MAX_CLEAR = 4095;

  /// How a sentence that says why a solve is not drawn begins.
  static final String CANNOT = "This solve cannot be drawn: its solved file ";

  /// A saved file that cannot be drawn. Its message is the sentence that says why.
  static final class Unreadable extends Exception {
    private static final long serialVersionUID = 1L;

    Unreadable(String because) {
      super(CANNOT + because);
    }
  }

  /// What the section holds that breaks the format.
  private static final class Damaged extends RuntimeException {
    private static final long serialVersionUID = 1L;
  }

  private final ByteBuffer data;
  private final List<String> strings = new ArrayList<>();
  private int first;
  private int last;

  private DrawingFile(ByteBuffer data) {
    this.data = data;
  }

  /// The drawing of a solved file as Studio gives it to a module, the Engine's envelope included.
  /// Empty for a structure with nothing to draw.
  ///
  /// @throws Unreadable for a file that is damaged or of another version
  static Optional<Drawing> read(byte[] saved) throws Unreadable {
    try {
      ByteBuffer file = checked(saved);
      int end = file.limit() - 2 * Integer.BYTES;
      int length = file.getInt(end);
      require(length >= 0 && length <= end - file.position());
      if (length == 0) {
        return Optional.empty();
      }
      var section = file.slice(end - length, length);
      Drawing drawing = new DrawingFile(section).drawing();
      require(!section.hasRemaining());
      return Optional.of(drawing);
    } catch (Damaged | BufferUnderflowException | IndexOutOfBoundsException unreadable) {
      throw new Unreadable("is damaged.");
    }
  }

  /// The component's own bytes of a solved file whose magic, version and checksum hold, at the byte
  /// after the version.
  ///
  /// @throws Unreadable for a file that is damaged or of another version
  static ByteBuffer checked(byte[] saved) throws Unreadable {
    try {
      ByteBuffer file = payload(saved);
      require(file.remaining() >= 4 * Integer.BYTES + 1);
      require(file.getInt() == MAGIC);
      int version = file.get();
      if (version != VERSION && version != WITHOUT_ENVELOPE) {
        throw new Unreadable(
            version < WITHOUT_ENVELOPE
                ? "is of an older version, so solve it again."
                : "is of a newer version than this extension reads.");
      }

      int checksummed = file.limit() - Integer.BYTES;
      var checksum = new CRC32();
      checksum.update(file.duplicate().position(0).limit(checksummed));
      require((int) checksum.getValue() == file.getInt(checksummed));
      return file;
    } catch (Damaged | BufferUnderflowException | IndexOutOfBoundsException unreadable) {
      throw new Unreadable("is damaged.");
    }
  }

  /// The component's own bytes inside the envelope that the Engine writes.
  private static ByteBuffer payload(byte[] saved) {
    var input = ByteBuffer.wrap(saved);
    for (byte expected : ENVELOPE) {
      require(input.get() == expected);
    }
    require(input.get() == 1);
    int context = input.getInt();
    require(context >= 0 && context <= input.remaining());
    input.position(input.position() + context);
    return input.slice();
  }

  private static void require(boolean holds) {
    if (!holds) {
      throw new Damaged();
    }
  }

  private Drawing drawing() {
    readStrings();
    List<Drawing.Column> stations = readStations();
    var tracks = new HashMap<String, List<OptionalInt>>();
    var marks = new ArrayList<Drawing.Mark>();
    var bands = new ArrayList<Drawing.Band>();
    var lines = new ArrayList<Drawing.Line>();
    int entries = readTracks(stations.size(), tracks);
    entries += readMarks(marks);
    entries += readBands(bands);
    entries += readLines(lines);
    require(!strings.isEmpty() || !stations.isEmpty() || entries > 0);
    return new Drawing(first, stations, tracks, marks, bands, lines);
  }

  private void readStrings() {
    var taken = new HashSet<String>();
    int count = count(MAX_ENTRIES);
    for (int i = 0; i < count; i++) {
      var bytes = new byte[data.get() & 0xff];
      data.get(bytes);
      String text = new String(bytes, StandardCharsets.US_ASCII);
      require(text.matches("[a-z0-9_:./-]{1,255}") && taken.add(text));
      strings.add(text);
    }
  }

  private List<Drawing.Column> readStations() {
    first = word(0, MAX_STATIONS - 1);
    int count = count(MAX_STATIONS);
    last = first + count - 1;
    var stations = new ArrayList<Drawing.Column>();
    for (int i = 0; i < count; i++) {
      stations.add(new Drawing.Column(coordinate(), coordinate()));
    }
    return stations;
  }

  private int readTracks(int stations, Map<String, List<OptionalInt>> tracks) {
    int count = count(MAX_TRACKS);
    for (int i = 0; i < count; i++) {
      String kind = strings.get(word(0, strings.size() - 1));
      require(data.getInt() == (long) stations * Integer.BYTES);
      var heights = new ArrayList<OptionalInt>();
      for (int station = 0; station < stations; station++) {
        int height = data.getInt();
        require(height == UNKNOWN_HEIGHT || height >= MIN_HEIGHT && height <= MAX_HEIGHT);
        heights.add(height == UNKNOWN_HEIGHT ? OptionalInt.empty() : OptionalInt.of(height));
      }
      require(tracks.put(kind, List.copyOf(heights)) == null);
    }
    return count;
  }

  private int readMarks(List<Drawing.Mark> marks) {
    int count = count(MAX_ENTRIES);
    for (int i = 0; i < count; i++) {
      String kind = strings.get(word(0, strings.size() - 1));
      int end = bodyEnd();
      if (kind.equals("support")) {
        marks.add(support());
        require(data.position() == end);
      }
      data.position(end);
    }
    return count;
  }

  private Drawing.Mark support() {
    int station = word(first, last);
    int planned = word(first, last);
    int x = coordinate();
    int z = coordinate();
    int side = data.get();
    require(side >= 0 && side <= Drawing.Mark.RIGHT);
    int outcome = data.get();
    require(outcome >= 0 && outcome <= Drawing.Mark.SKIPPED);
    int reason = word(NONE, strings.size() - 1);
    require((reason == NONE) == (outcome == 0));
    int lowest = 0;
    int highest = 0;
    if (outcome != Drawing.Mark.SKIPPED) {
      lowest = word(MIN_HEIGHT, MAX_HEIGHT);
      highest = word(lowest, MAX_HEIGHT);
    }
    String why = reason == NONE ? "" : strings.get(reason);
    return new Drawing.Mark(station, planned, x, z, side, outcome, why, lowest, highest);
  }

  private int readBands(List<Drawing.Band> bands) {
    int count = count(MAX_BANDS);
    for (int i = 0; i < count; i++) {
      String kind = strings.get(word(0, strings.size() - 1));
      int end = bodyEnd();
      if (kind.equals("road") || kind.equals("water")) {
        int name = word(NONE, strings.size() - 1);
        int from = word(first, last);
        int to = word(from, last);
        int surface = word(MIN_HEIGHT, MAX_HEIGHT);
        int asked = word(0, MAX_CLEAR);
        int found = word(0, MAX_CLEAR);
        String named = name == NONE ? "" : strings.get(name);
        bands.add(new Drawing.Band(kind, named, from, to, surface, asked, found));
        require(data.position() == end);
      }
      data.position(end);
    }
    return count;
  }

  private int readLines(List<Drawing.Line> lines) {
    int count = count(MAX_LINES);
    for (int i = 0; i < count; i++) {
      String kind = strings.get(word(0, strings.size() - 1));
      int end = bodyEnd();
      if (LINES.contains(kind)) {
        int positions = word(2, MAX_POSITIONS);
        var line = new ArrayList<Drawing.Position>();
        for (int at = 0; at < positions; at++) {
          int x = word(-MAX_COORDINATE, MAX_COORDINATE + 1);
          int z = word(-MAX_COORDINATE, MAX_COORDINATE + 1);
          int y = word(MIN_HEIGHT, MAX_HEIGHT + 1);
          line.add(new Drawing.Position(x, y, z));
        }
        lines.add(new Drawing.Line(kind, line));
        require(data.position() == end);
      }
      data.position(end);
    }
    return count;
  }

  /// Reads the length of an entry and gives where its body ends.
  private int bodyEnd() {
    int length = data.getInt();
    require(length >= 0 && length <= data.remaining());
    return data.position() + length;
  }

  private int count(int most) {
    return word(0, most);
  }

  private int word(int least, int most) {
    int value = data.getInt();
    require(value >= least && value <= most);
    return value;
  }

  private int coordinate() {
    return word(-MAX_COORDINATE, MAX_COORDINATE);
  }
}
