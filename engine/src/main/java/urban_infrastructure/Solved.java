package urban_infrastructure;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// Reads a structure's solved file, the AEUI format that `docs/formats.md` in the repository
/// describes. The authoring part's `SolvedWriter` writes it.
///
/// Everything in the file is checked before any of it is used. What comes out can be handed to the
/// Engine as it is: no constructor of the extension API refuses a value this reader has let
/// through.
public final class Solved {
  /// `AEUI` in ASCII.
  public static final int MAGIC = 0x41455549;

  /// The version this reader and the writer share.
  public static final int VERSION = 1;

  /// The largest file, 16 MiB.
  public static final int MAX_BYTES = 16_777_216;

  /// The farthest x or z from 0, which is the farthest the Engine lays a walked sweep.
  public static final int MAX_COORDINATE = 33_554_432;

  /// The lowest world height.
  public static final int MIN_HEIGHT = -2048;

  /// The highest world height.
  public static final int MAX_HEIGHT = 2047;

  /// The farthest a section, a slot or the end of a brace lies from the line or from what it
  /// follows.
  public static final int MAX_OFFSET = 4096;

  /// The most stations of a line.
  public static final int MAX_STATIONS = 1_048_576;

  /// The number of spatial classes a part can have. Their codes are the places in the array of
  /// roles that [#read] takes: body, surface, edge, overlay, fixture and earth that yields.
  public static final int CLASSES = 6;

  static final int NONE = -1;

  private static final int INPUT_BYTES = 38;
  private static final int NAME_BYTES = 2;
  private static final int STATE_BYTES = 6;
  private static final int PROPERTY_BYTES = 4;
  private static final int PART_BYTES = 7;
  private static final int CORNER_BYTES = 12;
  private static final int KEY_BYTES = 8;
  private static final int SECTION_BYTES = 20;
  private static final int SLOT_BYTES = 24;
  private static final int POINT_BYTES = 13;
  private static final int BRACE_BYTES = 52;
  private static final int SUPPORT_BYTES = 15;
  private static final int CELL_BYTES = 20;

  private final Wire wire;
  private final Role[] roles;
  private final List<Name> names = new ArrayList<Name>();
  private final List<BlockState> palette = new ArrayList<BlockState>();
  private final List<Part> parts = new ArrayList<Part>();
  private final List<SolvedCell> cells = new ArrayList<SolvedCell>();
  private int revision;
  private SolvedLine line;

  private Solved(Wire wire, Role[] roles) {
    this.wire = wire;
    this.roles = roles;
  }

  /// Reads a solved file, once its inputs are known to be those of today.
  ///
  /// @param bytes the file, as the Engine gives it
  /// @param roles the role of each spatial class, at the places [#CLASSES] lists, null for a class
  ///   the kind never uses
  /// @param inputs what the structure is made from now
  /// @param formation the structure's formation file, or null when it has none
  /// @return the solution
  /// @throws LoweringRefusal with the reason `stale_solution` when the inputs or the formation are
  ///   not those of the solve, and with a sentence when the file is damaged or of a later version
  public static Solved read(
      ByteBuffer bytes, Role[] roles, SolvedInputs inputs, ByteBuffer formation)
      throws LoweringRefusal {
    var solved = new Solved(new Wire(bytes, MAX_BYTES), roles);
    solved.readHeader(inputs, formation);
    solved.readTables();
    if (solved.wire.choice("line flag", 1) == 1) solved.line = solved.readLine();
    solved.readCells();
    solved.wire.finish();
    return solved;
  }

  /// @return the revision of the solver that wrote the file, which decides nothing
  public int revision() {
    return revision;
  }

  /// @return the line and what is laid along it, or null for a structure without one
  public SolvedLine line() {
    return line;
  }

  /// @return the cells set or cleared one by one, in order of x, then z, then y, each once
  public List<SolvedCell> cells() {
    return cells;
  }

  // The header

  private void readHeader(SolvedInputs inputs, ByteBuffer formation) throws LoweringRefusal {
    if (wire.word("magic") != MAGIC) {
      throw new LoweringRefusal("Saved solution is not a solved file of Urban Infrastructure.");
    }
    int version = wire.octet("version");
    if (version != VERSION) {
      throw new LoweringRefusal(
          "Saved solution has format version "
              + version
              + ", and this component reads version "
              + VERSION
              + ". Solve the structure again, or install the component that solved it.");
    }
    revision = wire.word("solver revision", 1, Wire.MAX_WORD);

    boolean fresh = wire.name("kind").equals(inputs.kind().text());
    if (!wire.digestIs("own digest", inputs.own())) fresh = false;
    if (!readInputs(inputs)) fresh = false;
    if (!readFormation(formation)) fresh = false;
    if (!fresh) throw new LoweringRefusal("stale_solution");
  }

  private boolean readInputs(SolvedInputs inputs) throws LoweringRefusal {
    int count = wire.count("inputs", INPUT_BYTES);
    boolean fresh = count == inputs.size();
    for (int i = 0; i < count; i++) {
      String member = wire.name("input member");
      int index = wire.word("input index", 0, Wire.MAX_WORD);
      // One that is not expected is compared with the structure's own digest, only to pass it.
      boolean expected = i < inputs.size();
      boolean same = wire.digestIs("input digest", expected ? inputs.digest(i) : inputs.own());
      if (!expected
          || !same
          || index != inputs.index(i)
          || !member.equals(inputs.member(i).text())) {
        fresh = false;
      }
    }
    return fresh;
  }

  private boolean readFormation(ByteBuffer formation) throws LoweringRefusal {
    if (wire.choice("formation flag", 1) == 0) return formation == null;

    int length = wire.word("formation length", 0, Wire.MAX_WORD);
    int checksum = wire.word("formation checksum");
    return formation != null
        && formation.remaining() == length
        && Wire.checksum(formation, length) == checksum;
  }

  // The tables that the rest of the file points into

  private void readTables() throws LoweringRefusal {
    int nameCount = wire.count("names", NAME_BYTES);
    for (int i = 0; i < nameCount; i++) {
      names.add(new Name(wire.name("name")));
    }

    int stateCount = wire.count("block states", STATE_BYTES);
    for (int i = 0; i < stateCount; i++) {
      palette.add(readState());
    }

    int partCount = wire.count("parts", PART_BYTES);
    for (int i = 0; i < partCount; i++) {
      parts.add(readPart());
    }
  }

  private BlockState readState() throws LoweringRefusal {
    String block = wire.token("block");
    int count = wire.count("block properties", PROPERTY_BYTES);
    var properties = new TreeMap<String, String>();

    int previous = NONE;
    for (int i = 0; i < count; i++) {
      int offset = wire.offset();
      String property = wire.token("block property");
      if (previous != NONE && !wire.precedes(previous, offset)) {
        throw Wire.damaged("the block property " + property + " is out of order or repeated");
      }
      previous = offset;
      properties.put(property, wire.token("block property value"));
    }
    return new BlockState(block, properties);
  }

  private Part readPart() throws LoweringRefusal {
    int code = wire.choice("spatial class", CLASSES - 1);
    Role role = roles[code];
    if (role == null) {
      throw Wire.damaged("it has a part of class " + code + ", which this kind never uses");
    }
    String tag = wire.token("tag");
    BlockState content = palette.get(index("block of a part", palette.size()));
    if (role.spatialClass() == SpatialClass.EARTH) {
      return Part.earth(role, tag, content, Firmness.YIELDING);
    }
    return Part.of(role, tag, content);
  }

  // The line

  private SolvedLine readLine() throws LoweringRefusal {
    int hostStation = wire.word("host station", SolvedLine.NO_HOST, MAX_STATIONS - 1);
    long height = wire.word("height of the line", MIN_HEIGHT, MAX_HEIGHT);

    int corners = wire.count("corners", CORNER_BYTES);
    if (corners < 2) throw Wire.damaged("the line has fewer than two corners");
    var path = new ArrayList<Anchor>();
    var radii = new ArrayList<Long>();
    for (int i = 0; i < corners; i++) {
      long x = coordinate("x of a corner");
      long z = coordinate("z of a corner");
      boolean end = i == 0 || i == corners - 1;
      path.add(new Anchor.At(new Position(x, height, z)));
      radii.add(Long.valueOf(wire.word("radius", 0, end ? 0 : MAX_COORDINATE)));
    }

    int stations = wire.word("number of stations", 1, MAX_STATIONS);
    List<Key> keys = readKeys(stations);
    var slots = new ArrayList<Slot>();
    var points = new ArrayList<List<SolvedSlotPoint>>();
    readSlots(slots, points);
    List<Brace> braces = readBraces(stations);
    var sweep = new Form.Sweep(path, radii, Path.Laying.WALKED, List.of(), slots, keys, braces);
    return new SolvedLine(hostStation, stations, sweep, points, readSupports(stations));
  }

  private List<Key> readKeys(int stations) throws LoweringRefusal {
    int count = wire.count("keys", KEY_BYTES);
    if (count == 0) throw Wire.damaged("the line has no key");

    var keys = new ArrayList<Key>();
    int next = 0;
    for (int i = 0; i < count; i++) {
      int station = wire.word("station of a key", next, stations - 1);
      next = station + 1;
      int sectionCount = wire.count("sections", SECTION_BYTES);
      var sections = new ArrayList<Section>();
      for (int j = 0; j < sectionCount; j++) {
        sections.add(readSection());
      }
      keys.add(new Key(new Place.Station(station), sections));
    }
    return keys;
  }

  private Section readSection() throws LoweringRefusal {
    int across = offset("across of a section");
    int up = offset("lowest cell of a section");
    int toUp = wire.word("highest cell of a section", up, MAX_OFFSET);
    Part part = part("part of a section");
    return new Section(across, up, toUp, part, optionalName("name of a section"));
  }

  private void readSlots(List<Slot> slots, List<List<SolvedSlotPoint>> points)
      throws LoweringRefusal {
    int count = wire.count("slots", SLOT_BYTES);
    for (int i = 0; i < count; i++) {
      Name name = name("name of a slot");
      int across = offset("across of a slot");
      int up = offset("height of a slot");
      int every = wire.word("spacing of a slot", 1, MAX_STATIONS);
      slots.add(new Slot(name, across, up, every, optionalName("section a slot follows")));

      int pointCount = wire.count("points of a slot", POINT_BYTES);
      var places = new ArrayList<SolvedSlotPoint>();
      for (int j = 0; j < pointCount; j++) {
        Position at = position("point of a slot");
        places.add(new SolvedSlotPoint(at, side(wire.choice("facing of a point", 3))));
      }
      points.add(places);
    }
  }

  private static Side side(int code) {
    if (code == 0) return Side.NORTH;
    if (code == 1) return Side.EAST;
    return code == 2 ? Side.SOUTH : Side.WEST;
  }

  private List<Brace> readBraces(int stations) throws LoweringRefusal {
    int count = wire.count("braces", BRACE_BYTES);
    var braces = new ArrayList<Brace>();
    for (int i = 0; i < count; i++) {
      Brace.End from = readEnd();
      Brace.End to = readEnd();
      int step = wire.word("step of a brace", -MAX_STATIONS, MAX_STATIONS);
      int every = wire.word("spacing of a brace", 1, MAX_STATIONS);
      int start = wire.word("first station of a brace", 0, stations - 1);
      Part flat = part("flat part of a brace");
      Part gentle = part("gentle part of a brace");
      Part diagonal = part("diagonal part of a brace");
      Part steep = part("steep part of a brace");
      var slopes = new Brace.Parts(flat, gentle, diagonal, steep);
      braces.add(new Brace(from, to, step, every, start, slopes));
    }
    return braces;
  }

  private Brace.End readEnd() throws LoweringRefusal {
    Name section = name("section of a brace's end");
    int across = offset("across of a brace's end");
    return new Brace.End(section, across, offset("height of a brace's end"));
  }

  private List<SolvedSupport> readSupports(int stations) throws LoweringRefusal {
    int count = wire.count("supports", SUPPORT_BYTES);
    var supports = new ArrayList<SolvedSupport>();
    int previousEntry = 0;
    int previousPlanned = 0;
    for (int i = 0; i < count; i++) {
      int entry = wire.word("entry of a support", previousEntry, Wire.MAX_WORD);
      if (entry > previousEntry) previousPlanned = 0;
      String part = name("part of a support").text();
      int planned = wire.word("planned station of a support", previousPlanned, stations - 1);
      previousEntry = entry;
      previousPlanned = planned;

      int outcome = wire.choice("outcome of a support", SolvedSupport.SKIPPED);
      String reason = outcome == SolvedSupport.PLACED ? "" : wire.token("reason of a support");
      supports.add(
          outcome == SolvedSupport.SKIPPED
              ? SolvedSupport.skipped(entry, part, planned, reason)
              : readStanding(entry, part, planned, reason, stations));
    }
    return supports;
  }

  private SolvedSupport readStanding(
      int entry, String part, int planned, String reason, int stations) throws LoweringRefusal {
    int first = wire.word("first station of a support", 0, stations - 1);
    int last = wire.word("last station of a support", first, stations - 1);
    int left = offset("left side of a support");
    int right = wire.word("right side of a support", left, MAX_OFFSET);
    int base = wire.word("base of a support", MIN_HEIGHT, MAX_HEIGHT);
    int top = wire.word("top of a support", base, MAX_HEIGHT);
    return SolvedSupport.standing(
        entry,
        part,
        planned,
        reason,
        new int[] {first, last},
        new int[] {left, right},
        new int[] {base, top});
  }

  // The cells

  private void readCells() throws LoweringRefusal {
    int count = wire.count("cells", CELL_BYTES);
    Position previous = null;
    for (int i = 0; i < count; i++) {
      Position at = position("cell");
      if (previous != null && !precedes(previous, at)) {
        throw Wire.damaged(
            "the cell " + at.x() + " " + at.y() + " " + at.z() + " is out of order or repeated");
      }
      previous = at;

      int expected = wire.word("block expected in a cell", NONE, palette.size() - 1);
      int part = wire.word("part of a cell", NONE, parts.size() - 1);
      if (expected == NONE && part == NONE) {
        throw Wire.damaged("a cell neither expects a block nor gets a part");
      }
      cells.add(
          new SolvedCell(
              at,
              expected == NONE ? null : palette.get(expected),
              part == NONE ? null : parts.get(part)));
    }
  }

  /// The order of the cells: by x, then z, then y.
  private static boolean precedes(Position left, Position right) {
    if (left.x() != right.x()) return left.x() < right.x();
    if (left.z() != right.z()) return left.z() < right.z();
    return left.y() < right.y();
  }

  // Single values

  /// Reads x, z and y, in the order every list of positions is sorted by.
  private Position position(String what) throws LoweringRefusal {
    long x = coordinate("x of a " + what);
    long z = coordinate("z of a " + what);
    return new Position(x, wire.word("y of a " + what, MIN_HEIGHT, MAX_HEIGHT), z);
  }

  private int coordinate(String what) throws LoweringRefusal {
    return wire.word(what, -MAX_COORDINATE, MAX_COORDINATE);
  }

  private int offset(String what) throws LoweringRefusal {
    return wire.word(what, -MAX_OFFSET, MAX_OFFSET);
  }

  private int index(String what, int size) throws LoweringRefusal {
    return wire.word(what, 0, size - 1);
  }

  private Part part(String what) throws LoweringRefusal {
    return parts.get(index(what, parts.size()));
  }

  private Name name(String what) throws LoweringRefusal {
    return names.get(index(what, names.size()));
  }

  private Optional<Name> optionalName(String what) throws LoweringRefusal {
    int index = wire.word(what, NONE, names.size() - 1);
    return index == NONE ? Optional.empty() : Optional.of(names.get(index));
  }
}
