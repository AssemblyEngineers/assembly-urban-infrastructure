package urban_infrastructure;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.jspecify.annotations.Nullable;

/// Checks the drawing section of a solved file, which Studio draws from and nothing is built from.
/// The lowerer refuses one whose length or form is wrong, as it does any other part of the file, so
/// that a defect in a writer shows when the structure is planned and not only when it is drawn.
///
/// A kind that this reader does not know is passed over by its length. A new kind therefore needs
/// no change here.
final class DrawingSection {
  private static final int WORD_BYTES = 4;
  private static final int STRING_BYTES = 2;
  private static final int STATION_BYTES = 8;
  private static final int ENTRY_BYTES = 8;

  private final Wire wire;
  private final List<String> strings = new ArrayList<String>();

  /// The structure's first and last station as the section has them. The last is before the first
  /// in a section without stations, so that no station of an entry is one of them.
  private int first;

  private int last;

  /// Where the body of the entry being read ends.
  private int bodyEnd;

  private DrawingSection(Wire wire) {
    this.wire = wire;
  }

  /// Reads the section and the length that follows it, which is the end of the file.
  ///
  /// @param line the structure's line, or null when it has none
  static void check(Wire wire, @Nullable SolvedLine line) throws LoweringRefusal {
    int length = wire.last("length of the drawing section");
    int room = wire.left() - WORD_BYTES;
    if (length != room) {
      throw wire.broken("the drawing section has " + room + " bytes and says " + length);
    }
    if (length > 0) {
      int end = wire.offset() + length;
      new DrawingSection(wire).read(line);
      if (wire.offset() != end) throw wire.broken("the drawing section is not as long as it says");
    }
    wire.word("length of the drawing section");
  }

  private void read(@Nullable SolvedLine line) throws LoweringRefusal {
    readStrings();
    int stations = readStations(line);
    int entries = readTracks(stations);
    entries += readMarks();
    entries += readBands();
    entries += readLines();

    if (strings.size() == 0 && stations == 0 && entries == 0) {
      throw wire.broken("a drawing section that holds nothing has no bytes");
    }
  }

  private void readStrings() throws LoweringRefusal {
    var taken = new TreeMap<String, String>();
    int count = wire.count("strings of the drawing", STRING_BYTES, Solved.MAX_ENTRIES);
    for (int i = 0; i < count; i++) {
      String text = wire.token("string of the drawing");
      if (taken.put(text, text) != null) throw wire.broken("a string of the drawing comes twice");
      strings.add(text);
    }
  }

  /// The stations are those of the structure's line, all of them or, without a line, none.
  private int readStations(@Nullable SolvedLine line) throws LoweringRefusal {
    first = wire.word("first station of the drawing", 0, Solved.MAX_STATIONS - 1);
    int count = wire.count("stations of the drawing", STATION_BYTES, Solved.MAX_STATIONS);
    boolean matches =
        line == null
            ? count == 0 && first == 0
            : count == line.last() - line.first() + 1 && first == line.first();
    if (!matches) throw wire.broken("the stations of the drawing are not those of the structure");

    last = first + count - 1;
    for (int i = 0; i < count; i++) {
      coordinate("x of a station");
      coordinate("z of a station");
    }
    return count;
  }

  /// Every track has one height for each station, whatever its kind.
  private int readTracks(int stations) throws LoweringRefusal {
    int count = wire.count("tracks", ENTRY_BYTES, Solved.MAX_TRACKS);
    var taken = new boolean[strings.size()];
    for (int i = 0; i < count; i++) {
      int kind = kind("track");
      if (taken[kind]) throw wire.broken("two tracks have one kind");
      taken[kind] = true;
      for (int station = 0; station < stations; station++) {
        int height = wire.word("height of a track");
        if (height != Solved.UNKNOWN_HEIGHT
            && (height < Solved.MIN_HEIGHT || height > Solved.MAX_HEIGHT)) {
          throw wire.broken("a height of a track is " + height);
        }
      }
      finishBody("track");
    }
    return count;
  }

  private int readMarks() throws LoweringRefusal {
    int count = wire.count("marks", ENTRY_BYTES, Solved.MAX_MARKS);
    for (int i = 0; i < count; i++) {
      if (strings.get(kind("mark")).equals("support")) {
        readSupport();
        finishBody("mark");
      } else {
        skipBody();
      }
    }
    return count;
  }

  private void readSupport() throws LoweringRefusal {
    wire.word("station of a mark", first, last);
    wire.word("planned station of a mark", first, last);
    coordinate("x of a mark");
    coordinate("z of a mark");
    wire.choice("side of a mark", SolvedSupport.RIGHT);
    int outcome = wire.choice("outcome of a mark", SolvedSupport.SKIPPED);
    int reason = wire.word("reason of a mark", Table.NONE, strings.size() - 1);
    if ((reason == Table.NONE) != (outcome == SolvedSupport.PLACED)) {
      throw wire.broken("a mark has a reason exactly when it was moved or left out");
    }
    if (outcome != SolvedSupport.SKIPPED) {
      int lowest = wire.word("lowest block of a mark", Solved.MIN_HEIGHT, Solved.MAX_HEIGHT);
      wire.word("highest block of a mark", lowest, Solved.MAX_HEIGHT);
    }
  }

  private int readBands() throws LoweringRefusal {
    int count = wire.count("bands", ENTRY_BYTES, Solved.MAX_BANDS);
    for (int i = 0; i < count; i++) {
      String kind = strings.get(kind("band"));
      if (kind.equals("road") || kind.equals("water")) {
        readBand();
        finishBody("band");
      } else {
        skipBody();
      }
    }
    return count;
  }

  private void readBand() throws LoweringRefusal {
    wire.word("name of a band", Table.NONE, strings.size() - 1);
    int from = wire.word("first station of a band", first, last);
    wire.word("last station of a band", from, last);
    wire.word("surface of a band", Solved.MIN_HEIGHT, Solved.MAX_HEIGHT);
    wire.word("clear height asked", 0, Solved.MAX_CLEAR);
    wire.word("clear height found", 0, Solved.MAX_CLEAR);
  }

  private int readLines() throws LoweringRefusal {
    int count = wire.count("lines", ENTRY_BYTES, Solved.MAX_LINES);
    for (int i = 0; i < count; i++) {
      if (strings.get(kind("line")).equals("face")) {
        readPositions();
        finishBody("line");
      } else {
        skipBody();
      }
    }
    return count;
  }

  /// The positions are corners of blocks, which reach one past the range of a block.
  private void readPositions() throws LoweringRefusal {
    int count = wire.word("number of positions of a line", 2, Solved.MAX_POSITIONS);
    for (int i = 0; i < count; i++) {
      wire.word("x of a position", -Solved.MAX_COORDINATE, Solved.MAX_COORDINATE + 1);
      wire.word("z of a position", -Solved.MAX_COORDINATE, Solved.MAX_COORDINATE + 1);
      wire.word("y of a position", Solved.MIN_HEIGHT, Solved.MAX_HEIGHT + 1);
    }
  }

  /// Reads the kind and the length of an entry, and keeps where its body ends.
  private int kind(String what) throws LoweringRefusal {
    int kind = wire.word("kind of a " + what, 0, strings.size() - 1);
    int length = wire.word("length of a " + what, 0, wire.left());
    bodyEnd = wire.offset() + length;
    return kind;
  }

  private void finishBody(String what) throws LoweringRefusal {
    if (wire.offset() != bodyEnd) throw wire.broken("a " + what + " is not as long as it says");
  }

  private void skipBody() throws LoweringRefusal {
    wire.skip("entry of an unknown kind", bodyEnd - wire.offset());
  }

  private void coordinate(String what) throws LoweringRefusal {
    wire.word(what, -Solved.MAX_COORDINATE, Solved.MAX_COORDINATE);
  }
}
