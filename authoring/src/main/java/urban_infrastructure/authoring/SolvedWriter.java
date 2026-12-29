package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.CRC32;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Role;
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
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.SolvedSupport;
import urban_infrastructure.StructureMembers;

/// Writes a structure's solved file, the AEUI format that `docs/formats.md` in the repository
/// describes. [Solved] reads it.
///
/// One solution has one encoding. The tables hold each value once, in the order the file first uses
/// it, and the supports, the cells and the columns of the lanes are sorted, so the order a solver
/// found those in leaves no trace.
public final class SolvedWriter {
  private static final int NONE = -1;

  private static final Comparator<SolvedCell> CELL_ORDER =
      Comparator.comparingLong((SolvedCell cell) -> cell.at().x())
          .thenComparingLong(cell -> cell.at().z())
          .thenComparingLong(cell -> cell.at().y());

  private static final Comparator<Position> POSITION_ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  private static final Comparator<Box> BOX_ORDER =
      Comparator.comparing(Box::min, POSITION_ORDER).thenComparing(Box::max, POSITION_ORDER);

  private static final Comparator<SolvedSupport> SUPPORT_ORDER =
      Comparator.comparingInt(SolvedSupport::entry)
          .thenComparingInt(SolvedSupport::planned)
          .thenComparingInt(SolvedSupport::side);

  /// The order of the columns of the lanes: by row, then along it.
  private static final Comparator<Position> LANE_ORDER =
      Comparator.comparingLong(Position::z).thenComparingLong(Position::x);

  private final Map<Name, Integer> names = new LinkedHashMap<>();
  private final Map<BlockState, Integer> palette = new LinkedHashMap<>();
  private final Map<Part, Integer> parts = new LinkedHashMap<>();
  private final Map<Integer, Role> roles = new LinkedHashMap<>();
  private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
  private final DataOutputStream data = new DataOutputStream(buffer);

  private SolvedWriter() {}

  /// A solution too large for its file. Its message is for the person who solves, so the solver
  /// gives it as the reason it stops.
  public static final class TooLarge extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private TooLarge(String message) {
      super(message);
    }

    static TooLarge solution(String size, int most) {
      return new TooLarge(
          "The solution takes "
              + size
              + ", and a solved file holds at most "
              + most
              + ". Split the structure into two shorter ones.");
    }
  }

  /// A structure that reaches to where its line cannot be laid beside a bend. The bend can lie
  /// outside the structure, since the Engine lays every column along the whole line. The message is
  /// for the person who solves, so the solver gives it as the reason it stops.
  public static final class Unlayable extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final transient Position bend;

    private Unlayable(long across, Position bend) {
      super(
          "The structure reaches "
              + Math.abs(across)
              + (across < 0 ? " to the left" : " to the right")
              + " of its line, where the line cannot be laid past its bend at X "
              + bend.x()
              + ", Z "
              + bend.z()
              + ". Give the bend another radius or the structure another width.");
      this.bend = bend;
    }

    /// @return the corner of the bend, at the height of the line
    public Position bend() {
      return bend;
    }
  }

  /// The line with the lanes of its host, to save with it: the columns that traffic drives on, each
  /// at the height of the block that is driven on. Any order gives the one encoding, since the
  /// columns are sorted here and merged into runs along x. A line that this is not called for says
  /// nothing about lanes: beside its line the whole `width` of its host is roadway, and at its
  /// slots the deck that the file lays, or the carried boxes where it has any.
  ///
  /// A column has one height, so a host that passes over itself at another height can't save its
  /// lanes. It does not call this, and says nothing of them.
  ///
  /// @param line the line, whose lanes, if it has any, are replaced
  /// @param columns every column of the lanes, none for a host without lanes, such as a towpath
  /// @throws IllegalArgumentException when a column is given at two heights
  public static SolvedLine withLanes(SolvedLine line, Set<Position> columns) {
    var runs = new ArrayList<Box>();
    Position from = null;
    Position to = null;
    for (Position column : columns.stream().sorted(LANE_ORDER).toList()) {
      require(
          to == null || column.z() != to.z() || column.x() != to.x(),
          "a column of the lanes has one height");
      boolean follows =
          to != null && column.z() == to.z() && column.x() == to.x() + 1 && column.y() == to.y();
      if (!follows) {
        if (from != null) runs.add(new Box(from, requireNonNull(to)));
        from = column;
      }
      to = column;
    }
    if (from != null) runs.add(new Box(from, requireNonNull(to)));

    return new SolvedLine(
        line.stations(),
        line.first(),
        line.last(),
        line.sweep(),
        line.slots(),
        line.pointLists(),
        line.supports(),
        Optional.of(List.copyOf(runs)));
  }

  /// Encodes the solution of a structure that carries nothing.
  ///
  /// @throws IllegalArgumentException when the inputs hold `carries`, since a file without boxes
  ///   would leave the element uncarried, and for what the other method throws it for
  /// @see #write(int, SolvedInputs, ByteBuffer, SolvedLine, List, List)
  public static ByteBuffer write(
      int revision,
      SolvedInputs inputs,
      @Nullable ByteBuffer formation,
      @Nullable SolvedLine line,
      List<SolvedCell> cells) {
    for (int i = 0; i < inputs.size(); i++) {
      if (inputs.member(i).equals(StructureMembers.CARRIES.name())) {
        throw new IllegalArgumentException(
            "The structure carries an element, so call write(revision, inputs, formation, line,"
                + " cells, carried) with the boxes of TypeLayout.carried()");
      }
    }
    return write(revision, inputs, formation, line, cells, List.of());
  }

  /// Encodes the solution of a structure that draws nothing in Studio.
  ///
  /// @see #write(int, SolvedInputs, ByteBuffer, SolvedLine, List, List, SolvedDrawing)
  public static ByteBuffer write(
      int revision,
      SolvedInputs inputs,
      @Nullable ByteBuffer formation,
      @Nullable SolvedLine line,
      List<SolvedCell> cells,
      List<Box> carried) {
    return write(revision, inputs, formation, line, cells, carried, SolvedDrawing.NONE);
  }

  /// Encodes a solution, and reads it back before returning it, so no solver can save a file that
  /// its lowerer would call damaged.
  ///
  /// @param revision the revision of the solver, from 1, for a person who compares two files
  /// @param inputs what the structure was solved from
  /// @param formation the structure's formation file, or null when it has none
  /// @param line the line and what is laid along it, or null for a structure without one
  /// @param cells the cells set or cleared one by one, in any order, each at most once
  /// @param carried the boxes in which the structure holds up the element it carries, in any order,
  ///   each at most once, as `TypeLayout.carried` gives them. Empty for a structure that carries
  ///   nothing
  /// @param drawing what Studio draws of the structure
  /// @return the file
  /// @throws TooLarge when the file without its drawing, one of its tables or the line would pass
  ///   its limit
  /// @throws Unlayable when the Engine could not lay a section beside a bend of the line
  /// @throws IllegalArgumentException when the solution holds something the format cannot
  public static ByteBuffer write(
      int revision,
      SolvedInputs inputs,
      @Nullable ByteBuffer formation,
      @Nullable SolvedLine line,
      List<SolvedCell> cells,
      List<Box> carried,
      SolvedDrawing drawing) {
    var writer = new SolvedWriter();
    List<SolvedCell> ordered = cells.stream().sorted(CELL_ORDER).toList();
    List<SolvedSupport> supports =
        line == null ? List.of() : line.supports().stream().sorted(SUPPORT_ORDER).toList();
    writer.collect(line, supports, ordered);

    try {
      writer.header(revision, inputs, formation);
      writer.tables();
      writer.data.writeByte(line == null ? 0 : 1);
      if (line != null) writer.line(line, supports);
      writer.cells(ordered);
      writer.carried(carried.stream().sorted(BOX_ORDER).toList());
      writer.drawing(DrawingWriter.section(drawing));
      writer.checksum();
    } catch (IOException e) {
      throw new UncheckedIOException("writing to memory failed", e);
    }

    int size = writer.buffer.size();
    if (size > Solved.MAX_BYTES) throw TooLarge.solution(size + " bytes", Solved.MAX_BYTES);
    ByteBuffer file = ByteBuffer.wrap(writer.buffer.toByteArray()).asReadOnlyBuffer();
    try {
      Solved.read(file, List.copyOf(writer.roles.values()), inputs, formation);
    } catch (LoweringRefusal refusal) {
      throw new IllegalArgumentException(refusal.getMessage(), refusal);
    }
    return file;
  }

  // The tables, filled in the order the file uses what they hold

  private void collect(
      @Nullable SolvedLine line, List<SolvedSupport> supports, List<SolvedCell> cells) {
    if (line != null) {
      requireWritable(line);
      collect(line.sweep(), line.slots());
    }
    for (SolvedSupport support : supports) {
      add(names, new Name(support.part()));
    }
    for (SolvedCell cell : cells) {
      if (cell.part() != null) add(cell.part());
    }
    // The states of the parts come first, since the parts are the first to use the palette.
    for (Part part : parts.keySet()) {
      add(palette, part.content());
    }
    for (SolvedCell cell : cells) {
      if (cell.expected() != null) add(palette, cell.expected());
    }
    requireRoom(names, "names");
    requireRoom(palette, "block states");
    requireRoom(parts, "parts");
  }

  private static void requireRoom(Map<?, ?> table, String entries) {
    if (table.size() > Solved.MAX_ENTRIES) {
      throw TooLarge.solution(table.size() + " " + entries, Solved.MAX_ENTRIES);
    }
  }

  private void collect(Form.Sweep sweep, List<Slot> slots) {
    for (Key key : sweep.keys()) {
      for (Section section : key.sections()) {
        add(section.part());
        section.name().ifPresent(name -> add(names, name));
      }
    }
    for (Slot slot : slots) {
      add(names, slot.name());
      slot.follows().ifPresent(name -> add(names, name));
    }
    for (Brace brace : sweep.braces()) {
      add(names, brace.from().section());
      add(names, brace.to().section());
      for (Part part : slopes(brace.parts())) {
        add(part);
      }
      brace.joints().ifPresent(joints -> slopes(joints).forEach(this::add));
    }
  }

  /// The format leaves out what the lowerer always does the same way, so a sweep that does it
  /// another way is refused here and not written wrong.
  private static void requireWritable(SolvedLine line) {
    Form.Sweep sweep = line.sweep();
    require(sweep.laying() == Path.Laying.WALKED, "a line is walked");
    require(sweep.profile().isEmpty(), "a line has keys in place of a fixed profile");
    require(line.slots().size() == line.pointLists().size(), "each slot has a list of points");
    require(
        following(sweep.slots()).equals(following(line.slots())),
        "the sweep has the slots that follow a section");
    require(
        line.slots().containsAll(sweep.slots()),
        "the sweep has a slot that the line's slots leave out");

    List<Position> corners = corners(sweep);
    long height = corners.getFirst().y();
    require(corners.stream().allMatch(at -> at.y() == height), "a line has one height");

    requireShort(corners);
    var path = new Path(corners, sweep.radii(), Path.Laying.WALKED);
    int stations = path.cells(0).size();
    require(
        stations == line.stations(),
        "the line has " + stations + " stations, not " + line.stations());
    requireLayable(sweep, corners, path);
  }

  private static List<Slot> following(List<Slot> slots) {
    return slots.stream().filter(slot -> slot.follows().isPresent()).toList();
  }

  private static void requireShort(List<Position> corners) {
    long length = 0;
    for (int i = 1; i < corners.size(); i++) {
      Position from = corners.get(i - 1);
      Position to = corners.get(i);
      length += Math.abs(to.x() - from.x()) + Math.abs(to.z() - from.z());
    }
    if (length >= Solved.MAX_STATIONS) {
      throw new TooLarge(
          "The line is "
              + length
              + " blocks long, measured along X and Z, and a structure's line has at most "
              + (Solved.MAX_STATIONS - 1)
              + ". Split the line into shorter ones.");
    }
  }

  /// Asks for each column of the structure what the Engine asks before it lays a sweep. Every
  /// column counts, since beside a fold a line can be laid farther out and not nearer in.
  private static void requireLayable(Form.Sweep sweep, List<Position> corners, Path path) {
    sweep.keys().stream()
        .flatMap(key -> key.sections().stream())
        .map(Section::across)
        .distinct()
        .sorted(Comparator.<Long>comparingLong(Math::abs).thenComparing(Comparator.naturalOrder()))
        .filter(across -> !path.fitsAt(across))
        .findFirst()
        .ifPresent(across -> {
          throw new Unlayable(across, unfitBend(corners, sweep.radii(), across));
        });
  }

  /// The bend at which a line first cannot be laid at an offset: the last one of the shortest part
  /// of the line, from its start, that cannot.
  private static Position unfitBend(List<Position> corners, List<Long> radii, long across) {
    for (int bend = 1; bend < corners.size() - 2; bend++) {
      var partRadii = new ArrayList<Long>(radii.subList(0, bend + 1));
      partRadii.add(0L);
      var part = new Path(corners.subList(0, bend + 2), partRadii, Path.Laying.WALKED);
      if (!part.fitsAt(across)) return corners.get(bend);
    }
    return corners.get(corners.size() - 2);
  }

  private static void require(boolean holds, String rule) {
    if (!holds) throw new IllegalArgumentException("This cannot be saved: " + rule + ".");
  }

  private static List<Position> corners(Form.Sweep sweep) {
    var corners = new ArrayList<Position>();
    for (Anchor anchor : sweep.path()) {
      if (!(anchor instanceof Anchor.At at)) {
        throw new IllegalArgumentException("This cannot be saved: a corner is a fixed position.");
      }
      corners.add(at.position());
    }
    return corners;
  }

  private void add(Part part) {
    require(part.payload().isEmpty(), "a part has no block entity data");
    int code = code(part);
    Role held = roles.putIfAbsent(code, part.role());
    require(held == null || held.equals(part.role()), "a class has one role");
    add(parts, part);
  }

  private static <T> void add(Map<T, Integer> table, T value) {
    table.putIfAbsent(value, table.size());
  }

  private static List<Part> slopes(Brace.Parts parts) {
    return List.of(parts.flat(), parts.gentle(), parts.diagonal(), parts.steep());
  }

  private static int code(Part part) {
    return switch (part.role().spatialClass()) {
      case BODY -> 0;
      case SURFACE -> 1;
      case EDGE -> 2;
      case OVERLAY -> 3;
      case FIXTURE -> 4;
      case EARTH -> {
        require(part.firmness().equals(Optional.of(Firmness.YIELDING)), "earth yields");
        yield 5;
      }
      case ENVELOPE -> 6;
    };
  }

  // The file, section by section

  private void header(int revision, SolvedInputs inputs, @Nullable ByteBuffer formation)
      throws IOException {
    data.writeInt(Solved.MAGIC);
    // The tables are collected, so the classes of the parts are known.
    data.writeByte(roles.containsKey(6) ? Solved.VERSION : Solved.WITHOUT_ENVELOPE);
    data.writeInt(revision);
    token(inputs.kind().text());
    digest(inputs.own());

    data.writeInt(inputs.size());
    for (int i = 0; i < inputs.size(); i++) {
      token(inputs.member(i).text());
      data.writeInt(inputs.index(i));
      digest(inputs.digest(i));
    }

    data.writeByte(formation == null ? 0 : 1);
    if (formation != null) {
      byte[] content = bytes(formation);
      data.writeInt(content.length);
      data.writeInt(crc(content));
    }
  }

  private void tables() throws IOException {
    data.writeInt(names.size());
    for (Name name : names.keySet()) {
      token(name.text());
    }

    data.writeInt(palette.size());
    for (BlockState state : palette.keySet()) {
      token(state.block());
      data.writeInt(state.properties().size());
      for (var property : state.properties().entrySet()) {
        token(property.getKey());
        token(property.getValue());
      }
    }

    data.writeInt(parts.size());
    for (Part part : parts.keySet()) {
      data.writeByte(code(part));
      token(part.tag());
      data.writeInt(index(palette, part.content()));
    }
  }

  private void line(SolvedLine line, List<SolvedSupport> supports) throws IOException {
    Form.Sweep sweep = line.sweep();
    List<Position> corners = corners(sweep);
    integer(corners.getFirst().y());
    data.writeInt(corners.size());
    for (int i = 0; i < corners.size(); i++) {
      integer(corners.get(i).x());
      integer(corners.get(i).z());
      integer(sweep.radii().get(i));
    }
    data.writeInt(line.stations());
    data.writeInt(line.first());
    data.writeInt(line.last());

    keys(sweep.keys());
    slots(line.slots(), line.pointLists());
    braces(sweep.braces());
    supports(supports);
    lanes(line.lanes());
  }

  private void keys(List<Key> keys) throws IOException {
    data.writeInt(keys.size());
    for (Key key : keys) {
      if (!(key.at() instanceof Place.Station station)) {
        throw new IllegalArgumentException("This cannot be saved: a key is at a station.");
      }
      integer(station.index());
      data.writeInt(key.sections().size());
      for (Section section : key.sections()) {
        integer(section.across());
        integer(section.up());
        integer(section.toUp());
        data.writeInt(index(parts, section.part()));
        optionalName(section.name());
      }
    }
  }

  private void slots(List<Slot> slots, List<List<SolvedSlotPoint>> points) throws IOException {
    data.writeInt(slots.size());
    for (int i = 0; i < slots.size(); i++) {
      Slot slot = slots.get(i);
      data.writeInt(index(names, slot.name()));
      integer(slot.across());
      integer(slot.up());
      integer(slot.every());
      optionalName(slot.follows());

      data.writeInt(points.get(i).size());
      for (SolvedSlotPoint point : points.get(i)) {
        data.writeInt(point.station());
        position(point.at());
        data.writeByte(code(point.facing()));
      }
    }
  }

  private static int code(Side side) {
    return switch (side) {
      case NORTH -> 0;
      case EAST -> 1;
      case SOUTH -> 2;
      case WEST -> 3;
      case UP, DOWN ->
          throw new IllegalArgumentException("This cannot be saved: a slot faces a level side.");
    };
  }

  private void braces(List<Brace> braces) throws IOException {
    data.writeInt(braces.size());
    for (Brace brace : braces) {
      for (Brace.End end : List.of(brace.from(), brace.to())) {
        data.writeInt(index(names, end.section()));
        integer(end.across());
        integer(end.up());
      }
      integer(brace.step());
      integer(brace.every());
      integer(brace.start());
      indices(brace.parts());
      data.writeByte(brace.joints().isPresent() ? 1 : 0);
      if (brace.joints().isPresent()) indices(brace.joints().get());
    }
  }

  /// The place of a value in its table. The tables are filled with every value before it is
  /// written.
  private static <K> int index(Map<K, Integer> table, K value) {
    return requireNonNull(table.get(value));
  }

  private void indices(Brace.Parts slopes) throws IOException {
    for (Part part : slopes(slopes)) {
      data.writeInt(index(parts, part));
    }
  }

  private void supports(List<SolvedSupport> supports) throws IOException {
    data.writeInt(supports.size());
    for (SolvedSupport support : supports) {
      data.writeInt(support.entry());
      data.writeInt(index(names, new Name(support.part())));
      data.writeInt(support.planned());
      data.writeByte(support.side());
      data.writeByte(support.outcome());
      if (support.outcome() != SolvedSupport.PLACED) token(support.reason());
      if (support.outcome() != SolvedSupport.SKIPPED) {
        data.writeInt(support.firstStation());
        data.writeInt(support.lastStation());
        data.writeInt(support.left());
        data.writeInt(support.right());
        data.writeInt(support.base());
        data.writeInt(support.top());
      }
    }
  }

  private void lanes(Optional<List<Box>> lanes) throws IOException {
    data.writeByte(lanes.isPresent() ? 1 : 0);
    if (lanes.isEmpty()) return;

    data.writeInt(lanes.get().size());
    for (Box run : lanes.get()) {
      Position from = run.min();
      Position to = run.max();
      require(from.z() == to.z() && from.y() == to.y(), "a run of a lane is one row at one height");
      integer(from.z());
      integer(from.x());
      integer(to.x());
      integer(from.y());
    }
  }

  private void cells(List<SolvedCell> cells) throws IOException {
    data.writeInt(cells.size());
    for (SolvedCell cell : cells) {
      position(cell.at());
      data.writeInt(cell.expected() == null ? NONE : palette.get(cell.expected()));
      data.writeInt(cell.part() == null ? NONE : parts.get(cell.part()));
    }
  }

  private void carried(List<Box> boxes) throws IOException {
    data.writeInt(boxes.size());
    for (Box box : boxes) {
      position(box.min());
      position(box.max());
    }
  }

  /// The drawing is last, with its length after it, so that it can be found from the end. Writes
  /// the drawing, or none where it would make the file larger than a solved file may be.
  private void drawing(byte[] section) throws IOException {
    // The length of the section and the checksum follow it.
    long size = (long) buffer.size() + section.length + 2 * Integer.BYTES;
    byte[] written = size > Solved.MAX_BYTES ? new byte[0] : section;
    data.write(written);
    data.writeInt(written.length);
  }

  private void checksum() throws IOException {
    data.writeInt(crc(buffer.toByteArray()));
  }

  // Single values

  /// Writes a number of the Engine's, which are longer than the format's. The reader then holds it
  /// to the narrower range of its field.
  private void integer(long value) throws IOException {
    require(value == (int) value, "the number " + value + " takes more than four bytes");
    data.writeInt((int) value);
  }

  private void position(Position at) throws IOException {
    integer(at.x());
    integer(at.z());
    integer(at.y());
  }

  private void optionalName(Optional<Name> name) throws IOException {
    data.writeInt(name.isEmpty() ? NONE : names.get(name.get()));
  }

  /// Writes a text of the token alphabet, each character of which takes one byte.
  private void token(String text) throws IOException {
    require(
        text.matches("[a-z0-9_:./-]{1,255}"),
        "\"" + text + "\" is not 1 to 255 characters from a to z, 0 to 9 and _ : . / -");
    data.writeByte(text.length());
    data.writeBytes(text);
  }

  private void digest(ByteBuffer digest) throws IOException {
    byte[] content = bytes(digest);
    require(content.length == 32, "a digest has 32 bytes, not " + content.length);
    data.write(content);
  }

  private static byte[] bytes(ByteBuffer buffer) {
    var content = new byte[buffer.remaining()];
    buffer.duplicate().get(content);
    return content;
  }

  private static int crc(byte[] content) {
    var checksum = new CRC32();
    checksum.update(content);
    return (int) checksum.getValue();
  }
}
