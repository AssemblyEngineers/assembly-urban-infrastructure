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
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.jspecify.annotations.Nullable;

/// Reads a structure's solved file, the AEUI format that `docs/formats.md` in the repository
/// describes. The authoring part's `SolvedWriter` writes it.
///
/// Everything in the file is checked before any of it is used. What comes out can be handed to the
/// Engine as it is: no constructor of the extension API refuses a value this reader has let
/// through.
public final class Solved {
  /// `AEUI` in ASCII.
  public static final int MAGIC = 0x41455549;

  /// The newest version, which a file with a part of the envelope class has. This reader and the
  /// writer share it.
  public static final int VERSION = 6;

  /// The version that differs only by not having that class. A file without such a part is of it,
  /// so its bytes are those that it had before [#VERSION].
  public static final int WITHOUT_ENVELOPE = 5;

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

  /// The most stations of a line. Its legs from corner to corner, each measured along x and along
  /// z, come to one less at most, since the Engine's work to lay a line grows with them.
  public static final int MAX_STATIONS = 1_048_576;

  /// The most entries of each table.
  public static final int MAX_ENTRIES = 65_536;

  /// The most properties of a block state.
  static final int MAX_PROPERTIES = 64;

  /// The height of a track of the drawing where it is not known.
  public static final int UNKNOWN_HEIGHT = 0x80000000;

  /// The most tracks of the drawing.
  public static final int MAX_TRACKS = 16;

  /// The most marks of the drawing.
  public static final int MAX_MARKS = 65_536;

  /// The most bands of the drawing.
  public static final int MAX_BANDS = 4096;

  /// The most lines of the drawing.
  public static final int MAX_LINES = 4096;

  /// The most positions of a line of the drawing.
  public static final int MAX_POSITIONS = 4096;

  /// The largest clear height of the drawing, from the bottom of the world's range to its top.
  public static final int MAX_CLEAR = 4095;

  /// The number of spatial classes a part can have, as `docs/formats.md` numbers them.
  private static final int CLASSES = 7;

  private static final int NONE = Table.NONE;
  private static final int INPUT_BYTES = 38;
  private static final int NAME_BYTES = 2;
  private static final int STATE_BYTES = 6;
  private static final int PROPERTY_BYTES = 4;
  private static final int PART_BYTES = 7;
  private static final int CORNER_BYTES = 12;
  private static final int KEY_BYTES = 8;
  private static final int SECTION_BYTES = 20;
  private static final int SLOT_BYTES = 24;
  private static final int POINT_BYTES = 17;
  private static final int BRACE_BYTES = 53;
  private static final int SUPPORT_BYTES = 16;
  private static final int CELL_BYTES = 20;
  private static final int BOX_BYTES = 24;
  private static final int LANE_BYTES = 16;

  private final Wire wire;
  private final Role[] roles = new Role[CLASSES];
  private final Table<Name> names;
  private final Table<BlockState> palette;
  private final Table<Part> parts;
  private final List<SolvedCell> cells = new ArrayList<SolvedCell>();
  private final List<Box> carried = new ArrayList<Box>();
  private int version;
  private int revision;
  private @Nullable SolvedLine line;
  private boolean sweptEnvelope;

  // Of the line being read: the structure's first and last station, and which names its sections
  // have.
  private int first;
  private int last;
  private boolean[] built = new boolean[0];

  private Solved(Wire wire) {
    this.wire = wire;
    names = new Table<Name>(wire, "name");
    palette = new Table<BlockState>(wire, "block state");
    parts = new Table<Part>(wire, "part");
  }

  /// Reads a solved file, once its inputs are known to be those of today.
  ///
  /// @param bytes the file, as the Engine gives it
  /// @param roles the roles the kind uses, in any order and at most one for each spatial class:
  ///   body, surface, edge, overlay, fixture, earth or envelope
  /// @param inputs what the structure is made from now
  /// @param formation the structure's formation file, or null when it has none
  /// @return the solution
  /// @throws LoweringRefusal with the reason `stale_solution` when the inputs or the formation are
  ///   not those of the solve or the bytes are not those of a file of this version, and with a
  ///   sentence when such a file breaks the format
  /// @throws IllegalStateException when two roles have one spatial class, or one has a class that
  ///   no part of a structure has, which is a mistake in the component
  public static Solved read(
      ByteBuffer bytes, List<Role> roles, SolvedInputs inputs, @Nullable ByteBuffer formation)
      throws LoweringRefusal {
    var solved = new Solved(new Wire(bytes, MAX_BYTES));
    solved.place(roles);
    solved.readHeader(inputs, formation);
    solved.readBody(carries(inputs), false);
    return solved;
  }

  /// Reads a solved file without asking what it was made from, for what another element reads of
  /// it: only its own element knows its inputs. See [HostSlots].
  static Solved open(ByteBuffer bytes, List<Role> roles) throws LoweringRefusal {
    var solved = new Solved(new Wire(bytes, MAX_BYTES));
    solved.place(roles);
    solved.readBody(solved.passHeader(), true);
    return solved;
  }

  /// Whether a solved file was made from the structure as it is now, some of its inputs aside, such
  /// as its kit.
  ///
  /// @param bytes a solved file of the structure
  /// @param inputs what the structure is made from now
  /// @param but the members whose element or file is not compared
  /// @throws LoweringRefusal when the bytes are not those of a solved file of this version
  public static boolean sameDesign(ByteBuffer bytes, SolvedInputs inputs, Name... but)
      throws LoweringRefusal {
    var wire = new Wire(bytes, MAX_BYTES);
    if (wire.word("magic") != MAGIC) throw Wire.stale();
    version(wire);
    wire.word("solver revision", 1, Wire.MAX_WORD);
    boolean same = wire.name("kind").equals(inputs.kind().text());
    if (!wire.digestIs("own digest", inputs.own())) same = false;

    // A component's lowering may call only what the Engine lists, so this is plain loops.
    int count = wire.count("inputs", INPUT_BYTES);
    boolean alike = count == inputs.size();
    for (int i = 0; i < count; i++) {
      String member = wire.name("input member");
      int index = wire.word("input index", 0, Wire.MAX_WORD);
      boolean expected = i < inputs.size();
      boolean digest = wire.digestIs("input digest", expected ? inputs.digest(i) : inputs.own());
      if (!expected || !member.equals(inputs.member(i).text()) || index != inputs.index(i)) {
        alike = false;
      } else if (!digest) {
        boolean aside = false;
        for (Name name : but) {
          if (member.equals(name.text())) aside = true;
        }
        if (!aside) alike = false;
      }
    }
    return same && alike;
  }

  /// Reads everything after the header.
  ///
  /// @param carries whether an input of the file is the element that `carries` names
  /// @param host whether a caller is reading a host in its own roles
  private void readBody(boolean carries, boolean host) throws LoweringRefusal {
    readTables(host);
    if (wire.choice("line flag", 1) == 1) line = readLine();
    readCells();
    readCarried(carries);
    DrawingSection.check(wire, line);
    names.finish();
    palette.finish();
    parts.finish();
  }

  /// @return the revision of the solver that wrote the file, which decides nothing
  public int revision() {
    return revision;
  }

  /// @return the line and what is laid along it, or null for a structure without one
  public @Nullable SolvedLine line() {
    return line;
  }

  /// @return the cells set or cleared one by one, in order of x, then z, then y, each once
  public List<SolvedCell> cells() {
    return cells;
  }

  /// @return the boxes in which the structure holds up the element it carries, sorted and each
  ///   once, empty for a structure on a path of its own
  public List<Box> carried() {
    return carried;
  }

  // The roles

  /// Puts each role at the number of its class.
  private void place(List<Role> given) {
    for (Role role : given) {
      int code = code(role);
      if (roles[code] != null) {
        throw new IllegalStateException(
            "two roles of one class: " + roles[code].name().text() + " and " + role.name().text());
      }
      roles[code] = role;
    }
  }

  private static int code(Role role) {
    SpatialClass spatialClass = role.spatialClass();
    if (spatialClass == SpatialClass.BODY) return 0;
    if (spatialClass == SpatialClass.SURFACE) return 1;
    if (spatialClass == SpatialClass.EDGE) return 2;
    if (spatialClass == SpatialClass.OVERLAY) return 3;
    if (spatialClass == SpatialClass.FIXTURE) return 4;
    if (spatialClass == SpatialClass.EARTH) return 5;
    if (spatialClass == SpatialClass.ENVELOPE) return 6;
    throw new IllegalStateException("no structure has a role like " + role.name().text());
  }

  // The header

  private static int version(Wire wire) throws LoweringRefusal {
    int version = wire.octet("version");
    if (version != VERSION && version != WITHOUT_ENVELOPE) throw Wire.stale();
    return version;
  }

  private void readHeader(SolvedInputs inputs, @Nullable ByteBuffer formation)
      throws LoweringRefusal {
    if (wire.word("magic") != MAGIC) throw Wire.stale();
    version = version(wire);
    revision = wire.word("solver revision", 1, Wire.MAX_WORD);

    boolean fresh = wire.name("kind").equals(inputs.kind().text());
    if (!wire.digestIs("own digest", inputs.own())) fresh = false;
    if (!readInputs(inputs)) fresh = false;
    if (!readFormation(formation)) fresh = false;
    if (!fresh) throw Wire.stale();
  }

  /// Passes the header, and says whether an input is the element that `carries` names.
  private boolean passHeader() throws LoweringRefusal {
    if (wire.word("magic") != MAGIC) throw Wire.stale();
    version = version(wire);
    revision = wire.word("solver revision", 1, Wire.MAX_WORD);
    wire.name("kind");
    wire.passDigest("own digest");

    boolean carries = false;
    int count = wire.count("inputs", INPUT_BYTES);
    for (int i = 0; i < count; i++) {
      String member = wire.name("input member");
      wire.word("input index", 0, Wire.MAX_WORD);
      wire.passDigest("input digest");
      if (member.equals(StructureMembers.CARRIES.name().text())) carries = true;
    }
    if (wire.choice("formation flag", 1) == 1) {
      wire.word("formation length", 0, Wire.MAX_WORD);
      wire.word("formation checksum");
    }
    return carries;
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

  private boolean readFormation(@Nullable ByteBuffer formation) throws LoweringRefusal {
    if (wire.choice("formation flag", 1) == 0) return formation == null;

    int length = wire.word("formation length", 0, Wire.MAX_WORD);
    int checksum = wire.word("formation checksum");
    return formation != null
        && formation.remaining() == length
        && Wire.checksum(formation, length) == checksum;
  }

  // The tables that the rest of the file points into

  private void readTables(boolean host) throws LoweringRefusal {
    int nameCount = wire.count("names", NAME_BYTES, MAX_ENTRIES);
    for (int i = 0; i < nameCount; i++) {
      String text = wire.name("name");
      names.add(text, new Name(text));
    }

    int stateCount = wire.count("block states", STATE_BYTES, MAX_ENTRIES);
    for (int i = 0; i < stateCount; i++) {
      readState();
    }

    int partCount = wire.count("parts", PART_BYTES, MAX_ENTRIES);
    for (int i = 0; i < partCount; i++) {
      readPart(host);
    }
  }

  private void readState() throws LoweringRefusal {
    String block = wire.token("block");
    int count = wire.count("block properties", PROPERTY_BYTES, MAX_PROPERTIES);
    var properties = new TreeMap<String, String>();

    // No token has a space, so two states cannot have one key.
    String key = block;
    int previous = NONE;
    for (int i = 0; i < count; i++) {
      int offset = wire.offset();
      String property = wire.token("block property");
      if (previous != NONE && !wire.precedes(previous, offset)) {
        throw wire.broken("a block property is out of order or repeated");
      }
      previous = offset;
      String value = wire.token("block property value");
      properties.put(property, value);
      key = key + " " + property + " " + value;
    }
    palette.add(key, new BlockState(block, properties));
  }

  /// A host reader tells the caller which spatial class it needs, in words.
  static LoweringRefusal missingRole(SpatialClass spatial) {
    return new LoweringRefusal(
        "The saved solution has a part of class "
            + spatial.text()
            + ", and the caller gives no role for it.");
  }

  /// The classes in the order of the part table's codes.
  private static SpatialClass spatialClass(int code) {
    if (code == 0) return SpatialClass.BODY;
    if (code == 1) return SpatialClass.SURFACE;
    if (code == 2) return SpatialClass.EDGE;
    if (code == 3) return SpatialClass.OVERLAY;
    if (code == 4) return SpatialClass.FIXTURE;
    if (code == 5) return SpatialClass.EARTH;
    return SpatialClass.ENVELOPE;
  }

  private void readPart(boolean host) throws LoweringRefusal {
    int code = wire.choice("spatial class", version == VERSION ? CLASSES - 1 : CLASSES - 2);
    Role role = roles[code];
    // The file is whole, and solving again would write the same, so this does not say to delete it.
    if (role == null) {
      if (host) throw missingRole(spatialClass(code));
      throw new LoweringRefusal(
          "The Saved solution has a part of class "
              + code
              + ", and this kind owns no role of that class. Its component has to give Solved.read"
              + " one.");
    }
    String tag = wire.token("tag");
    int state = palette.index("block of a part");
    BlockState content = palette.get(state);
    parts.add(
        code + " " + tag + " " + state,
        role.spatialClass() == SpatialClass.EARTH
            ? Part.earth(role, tag, content, Firmness.YIELDING)
            : Part.of(role, tag, content));
  }

  // The line

  private SolvedLine readLine() throws LoweringRefusal {
    long height = wire.word("height of the line", MIN_HEIGHT, MAX_HEIGHT);
    var path = new ArrayList<Anchor>();
    var radii = new ArrayList<Long>();
    long length = readCorners(height, path, radii);

    // No arc is longer than the corner it cuts off, so a line has at most a station for each step
    // along its legs and one more.
    int stations = wire.word("number of stations", 1, (int) length + 1);
    first = wire.word("structure's first station", 0, stations - 1);
    last = wire.word("structure's last station", first, stations - 1);
    built = new boolean[names.size()];

    List<Key> keys = readKeys(stations);
    var slots = new ArrayList<Slot>();
    var placed = new ArrayList<Slot>();
    var points = new ArrayList<List<SolvedSlotPoint>>();
    readSlots(slots, placed, points);
    List<Brace> braces = readBraces();
    var sweep = new Form.Sweep(path, radii, Path.Laying.WALKED, List.of(), placed, keys, braces);
    List<SolvedSupport> supports = readSupports();
    return new SolvedLine(stations, first, last, sweep, slots, points, supports, readLanes());
  }

  /// Reads the corners and their radii, and gives the length of the legs between them.
  private long readCorners(long height, List<Anchor> path, List<Long> radii)
      throws LoweringRefusal {
    int count = wire.count("corners", CORNER_BYTES);
    if (count < 2) throw wire.broken("the line has fewer than two corners");

    long length = 0;
    int previousX = 0;
    int previousZ = 0;
    for (int i = 0; i < count; i++) {
      int x = coordinate("x of a corner");
      int z = coordinate("z of a corner");
      boolean end = i == 0 || i == count - 1;
      int radius = wire.word("radius", 0, end ? 0 : MAX_COORDINATE);
      if (i > 0) length += distance(previousX, x) + distance(previousZ, z);
      if (length >= MAX_STATIONS) {
        throw wire.broken("the line is longer than " + (MAX_STATIONS - 1) + " blocks");
      }
      previousX = x;
      previousZ = z;
      path.add(new Anchor.At(new Position(x, height, z)));
      radii.add(Long.valueOf(radius));
    }
    return length;
  }

  private static long distance(long from, long to) {
    return from < to ? to - from : from - to;
  }

  /// Reads the keys. The Engine lays the first key's sections from the start of the line and the
  /// last key's to its end, so a structure that covers a part of its line has a key without
  /// sections on each side that it stops short of.
  private List<Key> readKeys(int stations) throws LoweringRefusal {
    int count = wire.count("keys", KEY_BYTES);
    if (count == 0) throw wire.broken("the line has no key");

    var keys = new ArrayList<Key>();
    int next = 0;
    int station = 0;
    int sectionCount = 0;
    for (int i = 0; i < count; i++) {
      station = wire.word("station of a key", next, stations - 1);
      next = station + 1;
      sectionCount = wire.count("sections", SECTION_BYTES);
      if (sectionCount > 0 && (station < first || station > last)) {
        throw wire.broken("a key outside the structure has sections");
      }
      if (i == 0 && first > 0 && (station > 0 || sectionCount > 0)) {
        throw wire.broken("no key without sections is at the start of the line");
      }

      var sections = new ArrayList<Section>();
      for (int j = 0; j < sectionCount; j++) {
        sections.add(readSection());
      }
      keys.add(new Key(new Place.Station(station), sections));
    }
    if (last < stations - 1 && (station != last + 1 || sectionCount > 0)) {
      throw wire.broken("the last key is not one without sections right after the structure");
    }
    return keys;
  }

  private Section readSection() throws LoweringRefusal {
    int across = offset("across of a section");
    int up = offset("lowest cell of a section");
    int toUp = wire.word("highest cell of a section", up, MAX_OFFSET);
    Part part = part("part of a section");
    int name = names.optionalIndex("name of a section");
    if (name == NONE) return new Section(across, up, toUp, part, Optional.empty());

    built[name] = true;
    return new Section(across, up, toUp, part, Optional.of(names.get(name)));
  }

  /// Reads the slots and their places.
  ///
  /// @param slots every slot
  /// @param placed those that follow a section, which the sweep lays. One that follows none is left
  ///   out, since the Engine would give it a place at every station
  private void readSlots(List<Slot> slots, List<Slot> placed, List<List<SolvedSlotPoint>> points)
      throws LoweringRefusal {
    int count = wire.count("slots", SLOT_BYTES);
    var taken = new boolean[names.size()];
    for (int i = 0; i < count; i++) {
      int name = names.index("name of a slot");
      if (taken[name]) throw wire.broken("two slots have one name");
      taken[name] = true;
      int across = offset("across of a slot");
      int up = offset("height of a slot");
      int every = wire.word("spacing of a slot", 1, MAX_STATIONS);
      int follows = names.optionalIndex("section a slot follows");
      if (follows != NONE && !built[follows]) {
        throw wire.broken("no key has the section a slot follows");
      }
      Optional<Name> followed =
          follows == NONE ? Optional.empty() : Optional.of(names.get(follows));
      var slot = new Slot(names.get(name), across, up, every, followed);
      slots.add(slot);
      if (follows != NONE) placed.add(slot);
      points.add(readPoints(every));
    }
  }

  private List<SolvedSlotPoint> readPoints(int every) throws LoweringRefusal {
    int count = wire.count("points of a slot", POINT_BYTES);
    var points = new ArrayList<SolvedSlotPoint>();
    int next = first;
    for (int i = 0; i < count; i++) {
      int station = wire.word("station of a point", next, last);
      if (station % every != 0) {
        throw wire.broken("a point is at station " + station + ", but every is " + every);
      }
      next = station + 1;
      Position at = position("point of a slot");
      points.add(new SolvedSlotPoint(station, at, side(wire.choice("facing of a point", 3))));
    }
    return points;
  }

  private static Side side(int code) {
    if (code == 0) return Side.NORTH;
    if (code == 1) return Side.EAST;
    return code == 2 ? Side.SOUTH : Side.WEST;
  }

  private List<Brace> readBraces() throws LoweringRefusal {
    int count = wire.count("braces", BRACE_BYTES);
    var braces = new ArrayList<Brace>();
    for (int i = 0; i < count; i++) {
      Brace.End from = readEnd();
      Brace.End to = readEnd();
      int step = wire.word("step of a brace", -MAX_STATIONS, MAX_STATIONS);
      int every = wire.word("spacing of a brace", 1, MAX_STATIONS);
      int start = wire.word("first station of a brace", first, last);
      var slopes = slopes("part of a brace");
      var joints = Optional.<Brace.Parts>empty();
      if (wire.choice("joint flag", 1) == 1) joints = Optional.of(slopes("joint of a brace"));
      braces.add(new Brace(from, to, step, every, start, slopes, joints));
    }
    return braces;
  }

  /// Reads a part for each slope band of a brace.
  private Brace.Parts slopes(String what) throws LoweringRefusal {
    Part flat = part("flat " + what);
    Part gentle = part("gentle " + what);
    Part diagonal = part("diagonal " + what);
    Part steep = part("steep " + what);
    return new Brace.Parts(flat, gentle, diagonal, steep);
  }

  private Brace.End readEnd() throws LoweringRefusal {
    Name section = section("section of a brace's end");
    int across = offset("across of a brace's end");
    return new Brace.End(section, across, offset("height of a brace's end"));
  }

  private List<SolvedSupport> readSupports() throws LoweringRefusal {
    int count = wire.count("supports", SUPPORT_BYTES);
    var supports = new ArrayList<SolvedSupport>();
    SolvedSupport previous = null;
    for (int i = 0; i < count; i++) {
      SolvedSupport support = readSupport();
      if (previous != null && !precedes(previous, support)) {
        throw wire.broken("a support is out of order or repeated");
      }
      previous = support;
      supports.add(support);
    }
    return supports;
  }

  private SolvedSupport readSupport() throws LoweringRefusal {
    int entry = wire.word("entry of a support", 0, Wire.MAX_WORD);
    String part = names.get(names.index("part of a support")).text();
    int planned = wire.word("planned station of a support", first, last);
    int side = wire.choice("side of a support", SolvedSupport.RIGHT);

    int outcome = wire.choice("outcome of a support", SolvedSupport.SKIPPED);
    String reason = outcome == SolvedSupport.PLACED ? "" : wire.token("reason of a support");
    if (outcome == SolvedSupport.SKIPPED) {
      return SolvedSupport.skipped(entry, part, planned, side, reason);
    }

    int from = wire.word("first station of a support", first, last);
    int to = wire.word("last station of a support", from, last);
    int left = offset("left side of a support");
    int right = wire.word("right side of a support", left, MAX_OFFSET);
    int base = wire.word("base of a support", MIN_HEIGHT, MAX_HEIGHT);
    int top = wire.word("top of a support", base, MAX_HEIGHT);
    return SolvedSupport.standing(
        entry,
        part,
        planned,
        side,
        reason,
        new int[] {from, to},
        new int[] {left, right},
        new int[] {base, top});
  }

  /// The order of the supports: by entry, then planned station, then side.
  private static boolean precedes(SolvedSupport left, SolvedSupport right) {
    if (left.entry() != right.entry()) return left.entry() < right.entry();
    if (left.planned() != right.planned()) return left.planned() < right.planned();
    return left.side() < right.side();
  }

  // The lanes

  /// Reads the flag and the runs of the lanes, which hold each column once and in one way: two runs
  /// of a row that touch have different heights.
  private Optional<List<Box>> readLanes() throws LoweringRefusal {
    if (wire.choice("lane flag", 1) == 0) return Optional.empty();

    int count = wire.count("lanes", LANE_BYTES);
    var lanes = new ArrayList<Box>();
    Box previous = null;
    for (int i = 0; i < count; i++) {
      int z = coordinate("z of a lane");
      int from = coordinate("first x of a lane");
      int to = coordinate("last x of a lane");
      int y = wire.word("y of a lane", MIN_HEIGHT, MAX_HEIGHT);
      if (to < from) throw wire.broken("a lane ends before it begins");

      var lane = new Box(new Position(from, y, z), new Position(to, y, z));
      if (previous != null) requireAfter(previous, lane);
      previous = lane;
      lanes.add(lane);
    }
    return Optional.of(lanes);
  }

  /// The order of the runs of lanes: by z, then by their first x, with no column in two.
  private void requireAfter(Box previous, Box lane) throws LoweringRefusal {
    long z = lane.min().z();
    long before = previous.min().z();
    if (z < before || z == before && lane.min().x() < previous.min().x()) {
      throw wire.broken("a lane is out of order");
    }
    if (z != before) return;
    if (lane.min().x() <= previous.max().x()) throw wire.broken("two lanes share a column");
    boolean touch = lane.min().x() == previous.max().x() + 1;
    if (touch && lane.min().y() == previous.min().y()) {
      throw wire.broken("two lanes that touch have one height");
    }
  }

  // The cells

  private void readCells() throws LoweringRefusal {
    int count = wire.count("cells", CELL_BYTES);
    Position previous = null;
    for (int i = 0; i < count; i++) {
      Position at = position("cell");
      if (previous != null && !precedes(previous, at)) {
        throw wire.broken(
            "the cell " + at.x() + " " + at.y() + " " + at.z() + " is out of order or repeated");
      }
      previous = at;

      int expected = palette.optionalIndex("block expected in a cell");
      int part = parts.optionalIndex("part of a cell");
      if (expected == NONE && part == NONE) {
        throw wire.broken("a cell neither expects a block nor gets a part");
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

  // The carried boxes

  private void readCarried(boolean carries) throws LoweringRefusal {
    int count = wire.count("carried boxes", BOX_BYTES);
    if (count > 0 && !carries) {
      throw wire.broken("it has carried boxes and no carried element");
    }

    Box previous = null;
    for (int i = 0; i < count; i++) {
      Position min = position("carried box");
      Position max = position("carried box");
      if (max.x() < min.x() || max.y() < min.y() || max.z() < min.z()) {
        throw wire.broken("a carried box ends before it begins");
      }
      var box = new Box(min, max);
      if (previous != null && !precedes(previous, box)) {
        throw wire.broken("a carried box is out of order or repeated");
      }
      previous = box;
      carried.add(box);
    }
  }

  /// Whether an input is the element that the member `carries` names, which is the one a carried
  /// box speaks of.
  private static boolean carries(SolvedInputs inputs) {
    for (int i = 0; i < inputs.size(); i++) {
      if (inputs.member(i).text().equals(StructureMembers.CARRIES.name().text())) return true;
    }
    return false;
  }

  /// The order of the carried boxes: by their lowest cells, then by their highest.
  private static boolean precedes(Box left, Box right) {
    if (precedes(left.min(), right.min())) return true;
    return !precedes(right.min(), left.min()) && precedes(left.max(), right.max());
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

  /// Whether a section, brace or joint uses the envelope class.
  boolean sweptEnvelope() {
    return sweptEnvelope;
  }

  /// Only the sweep reads parts here. The cells beside it read the table directly.
  private Part part(String what) throws LoweringRefusal {
    Part part = parts.get(parts.index(what));
    if (part.role().spatialClass() == SpatialClass.ENVELOPE) sweptEnvelope = true;
    return part;
  }

  /// Reads the name of a section, which one of the keys has.
  private Name section(String what) throws LoweringRefusal {
    int index = names.index(what);
    if (!built[index]) throw wire.broken("no key has the " + what);
    return names.get(index);
  }
}
