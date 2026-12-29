package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Refusal;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import urban_infrastructure.Fixtures;
import urban_infrastructure.HostSlots;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.SolvedSupport;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;

/// Where the parts of a `fixtures` element are wanted: at every so many stations of a line, or at
/// the places of a slot of the structure it carries. A place that cannot be used is not moved, so
/// the others stay where they are.
///
/// @param corners the corners of the line, all at one height
/// @param radii the radius at each corner
/// @param stations how many stations the line has
/// @param centre the cell of each of those stations on the line
/// @param first the first station of the stretch
/// @param last the last station of the stretch
/// @param spots the places, in order of their station and then their side
/// @param host the blocks that the host sets, by their cells: at a slot, and beside the line of a
///   host that saved its lanes
/// @param cleared the cells that the host empties: at a slot, and beside a line where a place lies
///   in a block of the host
/// @param roadway the surface of the road that the line is carried by, or none. At a slot it is
///   read unless `faces = line` is written: that of the road the host carries, or else the host's
///   own deck, without the columns of the slot's places. A host that saved its lanes has those and
///   nothing else
/// @param source the member that gives the places, which a stop about them names
record FixtureSpots(
    List<Position> corners,
    List<Long> radii,
    int stations,
    List<Path.Cell> centre,
    int first,
    int last,
    List<FixtureSpots.Spot> spots,
    Map<Position, BlockState> host,
    Set<Position> cleared,
    Set<Position> roadway,
    StopSubject source) {
  private static final Name PATH = StructureMembers.PATH.name();
  private static final Name CARRIES = StructureMembers.CARRIES.name();
  private static final Name FROM = StructureMembers.FROM.name();
  private static final Name TO = StructureMembers.TO.name();
  private static final Name FROM_AT = StructureMembers.FROM_AT.name();
  private static final Name TO_AT = StructureMembers.TO_AT.name();
  private static final Name SOLVED = StructureMembers.SOLVED.name();
  private static final Name SLOT = Fixtures.SLOT.name();
  private static final Name EVERY = Fixtures.EVERY.name();
  private static final Name SIDE = Fixtures.SIDE.name();
  private static final Name OFFSET = Fixtures.OFFSET.name();

  /// One place for a part.
  ///
  /// @param station the station of the line it is at
  /// @param side `SolvedSupport.CENTER`, `LEFT` or `RIGHT`
  /// @param across how many blocks to the right of the line it is
  /// @param at the cell the part's origin goes to
  /// @param facing the way the line faces there, which is the part's forward
  /// @param unlaid whether the line of its offset cannot be laid at the station, so that `at` is
  ///   only about where the place would be
  /// @param onRoad whether the line at the station is a road
  record Spot(
      int station,
      int side,
      int across,
      Position at,
      Side facing,
      boolean unlaid,
      boolean onRoad) {}

  /// A slot of the host that the element's `slot` names.
  private record Row(int slot, int side) {}

  /// The first and the last station of the stretch of a slot's line.
  private record Ends(int first, int last) {}

  /// The blocks of a host and the cells it empties, as the places see them.
  private record Hosted(Map<Position, BlockState> blocks, Set<Position> cleared) {
    private static final Hosted NONE = new Hosted(Map.of(), Set.of());
  }

  /// A written choice wins. Only a slot with a roadway defaults to facing it.
  boolean facesRoad(Element element) {
    Name faces = Fixtures.FACES.name();
    if (element.has(faces)) {
      return element.choice(faces) == Fixtures.FACES_ROAD;
    }
    return element.has(CARRIES) && element.has(SLOT) && !roadway.isEmpty();
  }

  static FixtureSpots read(Problem problem) {
    Element element = problem.element();
    if (element.has(SLOT)) {
      return atSlot(problem);
    }
    return along(problem);
  }

  private static FixtureSpots along(Problem problem) {
    Element element = problem.element();
    long every = element.has(EVERY) ? element.integer(EVERY) : Fixtures.DEFAULT_EVERY;
    requireEvery(problem, every);
    int side = element.has(SIDE) ? element.choice(SIDE) : Fixtures.SIDE_CENTER;
    int offset = offset(problem, side);

    StructureLine line = StructureLine.read(problem);
    Walk walk =
        walk(
            problem, flat(line.corners()), line.radii(), line.first(), line.last(), problem::lower);
    var beside = new Beside(problem, walk, flat(line.corners()), line.radii());
    Optional<HostSlots> saved =
        element.has(CARRIES) ? saved(problem, element.element(CARRIES)) : Optional.empty();
    Optional<Set<Position>> lanes = laneCells(problem, saved.flatMap(HostSlots::lanes));
    Optional<Set<Position>> laneColumns = lanes.map(FixtureSpots::columns);
    var spots = new ArrayList<Spot>();
    for (long at = (line.first() + every - 1) / every * every; at <= line.last(); at += every) {
      int station = (int) at;
      for (int across : across(side, offset)) {
        Optional<Position> laid = beside.cell(across, station);
        Position cell = laid.orElseGet(() -> estimate(walk.station(station), across));
        long height = line.stations().get(station).y() + 1;
        boolean onRoad =
            laneColumns
                .map(found -> found.contains(column(walk.station(station).at())))
                .orElseGet(() -> element.has(CARRIES));
        spots.add(
            new Spot(
                station,
                sideOf(across),
                across,
                new Position(cell.x(), height, cell.z()),
                walk.station(station).facing(),
                laid.isEmpty(),
                onRoad));
      }
    }
    if (spots.isEmpty()) {
      Name given = element.has(PATH) ? PATH : CARRIES;
      throw refusal(
          problem,
          element.has(EVERY) ? EVERY : given,
          "has no place for a part: no station from "
              + line.first()
              + " to "
              + line.last()
              + " is a multiple of "
              + every
              + ".");
    }

    Set<Position> roadway = Set.of();
    if (element.has(CARRIES)) {
      // StructureLine has read the host, so this does not fail.
      roadway =
          lanes.orElseGet(
              () -> new TreeSet<>(HostLine.read(problem, element.element(CARRIES)).roadway()));
    }
    Hosted hosted = lanes.isPresent() ? under(problem, saved.orElseThrow(), spots) : Hosted.NONE;
    return new FixtureSpots(
        flat(line.corners()),
        line.radii(),
        walk.stations(),
        walk.centre(),
        line.first(),
        line.last(),
        List.copyOf(spots),
        hosted.blocks(),
        hosted.cleared(),
        roadway,
        line.source());
  }

  /// What the places beside a line see of the blocks of a host that saved its lanes: every block it
  /// sets, built or not, so that parts, arms and runs keep out of them and stand on them as over
  /// the built host. Where a place of the row lies in one, the cells the host empties count too, as
  /// at a slot. Elsewhere they do not, so that a part on a flat walk is not skipped for a plant
  /// that the host will clear.
  private static Hosted under(Problem problem, HostSlots saved, List<Spot> spots) {
    Name host = problem.element().element(CARRIES);
    Hosted hosted = hosted(saved, lowered(problem, host, saved));
    boolean raised = spots.stream().anyMatch(spot -> hosted.blocks().containsKey(spot.at()));
    return raised ? hosted : new Hosted(hosted.blocks(), Set.of());
  }

  private static Hosted hosted(HostSlots slots, Map<Position, LoweredCell> laid) {
    return new Hosted(blocks(laid), Collections.unmodifiableSet(new TreeSet<>(slots.cleared())));
  }

  /// The cells of the stations beside a line. The Engine lays a line only inside the site, so where
  /// the line of an offset leaves it, each station is asked for alone, on a line moved so that the
  /// station lands in the middle of the site. A moved line has the same cells, moved with it. Where
  /// a bend is too tight for an offset the Engine lays none of its line, so each station is then
  /// asked for on a piece of the line that holds the bends next to it, which its cell depends on.
  private static final class Beside {
    private final Problem problem;
    private final Walk walk;
    private final Piece whole;
    private final Map<Integer, List<Piece>> pieces = new HashMap<>();
    private final Set<Integer> leaving = new HashSet<>();

    /// A run of the line's corners, and the cell of each of its stations.
    ///
    /// @param begins whether it begins where the line does
    /// @param ends whether it ends where the line does
    private record Piece(
        List<Position> corners,
        List<Long> radii,
        List<Path.Cell> cells,
        boolean begins,
        boolean ends) {

      /// How far the line goes on in this piece on both sides of a station. Where the line itself
      /// ends, nothing is missing.
      int reach(int station) {
        return Math.min(
            begins ? Integer.MAX_VALUE : station,
            ends ? Integer.MAX_VALUE : cells.size() - 1 - station);
      }
    }

    Beside(Problem problem, Walk walk, List<Position> corners, List<Long> radii) {
      this.problem = problem;
      this.walk = walk;
      this.whole = new Piece(corners, radii, walk.centre(), true, true);
    }

    /// The station's cell on the line of an offset, or nothing where no piece of the line with the
    /// station on it can be laid at the offset. Of the pieces that have the station, the one that
    /// reaches furthest past it on both sides counts, so that a bend next to it is left out only
    /// where it is the one that is too tight.
    Optional<Position> cell(int across, int station) {
      Path.Cell centre = walk.station(station);
      if (across == 0) {
        return Optional.of(centre.at());
      }
      if (walk.fitsAt(across)) {
        if (!leaving.contains(across)) {
          try {
            return Optional.of(walk.cell(across, station));
          } catch (Refusal outside) {
            leaving.add(across);
          }
        }
        return Optional.of(moved(whole, across, station));
      }
      Piece best = null;
      int bestOn = -1;
      for (Piece piece : pieces.computeIfAbsent(across, this::fitting)) {
        int on = piece.cells().indexOf(centre);
        if (on >= 0 && (best == null || piece.reach(on) > best.reach(bestOn))) {
          best = piece;
          bestOn = on;
        }
      }
      return best == null ? Optional.empty() : Optional.of(moved(best, across, bestOn));
    }

    /// The pieces of at most four corners that can be laid at an offset, the longest first.
    private List<Piece> fitting(int across) {
      List<Position> corners = whole.corners();
      var fitting = new ArrayList<Piece>();
      for (int size = Math.min(4, corners.size()); size >= 2; size--) {
        for (int i = 0; i + size <= corners.size(); i++) {
          var rounded = new ArrayList<>(whole.radii().subList(i, i + size));
          rounded.set(0, 0L);
          rounded.set(size - 1, 0L);
          var path = new Path(corners.subList(i, i + size), rounded, Path.Laying.WALKED);
          if (path.fitsAt(across)) {
            fitting.add(
                new Piece(
                    path.corners(),
                    path.radii(),
                    path.cells(0),
                    i == 0,
                    i + size == corners.size()));
          }
        }
      }
      return fitting;
    }

    private Position moved(Piece piece, int across, int station) {
      Position about = estimate(piece.cells().get(station), across);
      Box site = problem.bounds();
      long east = (site.min().x() + site.max().x()) / 2 - about.x();
      long south = (site.min().z() + site.max().z()) / 2 - about.z();
      List<Position> moved =
          piece.corners().stream()
              .map(at -> new Position(at.x() + east, at.y(), at.z() + south))
              .toList();
      Position found =
          walk(problem, moved, piece.radii(), station, station, problem::lower)
              .cell(across, station);
      return new Position(found.x() - east, found.y(), found.z() - south);
    }
  }

  /// About where a station's cell of an offset line is: beside its cell on the line.
  private static Position estimate(Path.Cell centre, int across) {
    Position ahead = Walk.step(centre.facing());
    Position at = centre.at();
    return new Position(at.x() - across * ahead.z(), at.y(), at.z() + across * ahead.x());
  }

  private static int offset(Problem problem, int side) {
    Element element = problem.element();
    boolean given = element.has(OFFSET);
    long offset = given ? element.integer(OFFSET) : 0;
    if (side == Fixtures.SIDE_CENTER && given) {
      throw refusal(
          problem,
          OFFSET,
          "has an offset for parts on the line. Set side to left, right or both, or leave offset"
              + " out.");
    }
    if (offset < 0 || offset > Solved.MAX_OFFSET) {
      throw refusal(
          problem,
          OFFSET,
          "needs an offset from 0 to " + Solved.MAX_OFFSET + ", not " + offset + ".");
    }
    if (side == Fixtures.SIDE_BOTH && offset == 0) {
      throw refusal(
          problem,
          given ? OFFSET : SIDE,
          "puts two parts in one place with side = both and no offset. Give an offset of 1 or"
              + " more.");
    }
    return (int) offset;
  }

  private static int[] across(int side, int offset) {
    return switch (side) {
      case Fixtures.SIDE_LEFT -> new int[] {-offset};
      case Fixtures.SIDE_RIGHT -> new int[] {offset};
      case Fixtures.SIDE_BOTH -> new int[] {-offset, offset};
      default -> new int[] {0};
    };
  }

  private static int sideOf(int across) {
    if (across < 0) {
      return SolvedSupport.LEFT;
    }
    return across > 0 ? SolvedSupport.RIGHT : SolvedSupport.CENTER;
  }

  /// These spots with the cells that the host gives up to the fixtures not counted as emptied.
  FixtureSpots givenUp(Set<Position> given) {
    var still = new TreeSet<>(cleared);
    still.removeAll(given);
    return new FixtureSpots(
        corners, radii, stations, centre, first, last, spots, host, still, roadway, source);
  }

  /// What the solved file of the host writes, a block or air at each cell, so that fixtures which
  /// are taken out leave those cells to the host. Empty where the element carries nothing, and
  /// where the host's file cannot be read.
  static Map<Position, BlockState> written(Problem problem) {
    var written = new TreeMap<Position, BlockState>(FixtureChanges.ORDER);
    Element element = problem.element();
    if (!element.has(CARRIES)) {
      return written;
    }
    Name host = element.element(CARRIES);
    try {
      Optional<HostSlots> saved = saved(problem, host);
      if (saved.isPresent()) {
        var air = new BlockState("minecraft:air", Map.of());
        for (SolvedCell cell : saved.get().cells()) {
          written.put(cell.at(), cell.part() == null ? air : cell.part().content());
        }
        written.putAll(blocks(lowered(problem, host, saved.get())));
      }
    } catch (Refusal unreadable) {
      // Only the cells that the file does give can be left to the host.
    }
    return written;
  }

  /// The block that the host of the slot takes out of each cell that it empties one by one.
  static Map<Position, BlockState> taken(Problem problem) {
    var taken = new TreeMap<Position, BlockState>(FixtureChanges.ORDER);
    for (SolvedCell cell : slots(problem, problem.element().element(CARRIES)).cells()) {
      if (cell.part() == null && cell.expected() != null) {
        taken.put(cell.at(), cell.expected());
      }
    }
    return taken;
  }

  private static FixtureSpots atSlot(Problem problem) {
    Element element = problem.element();
    requireSlotAlone(problem);
    Name host = element.element(CARRIES);
    HostSlots slots = slots(problem, host);
    List<Row> rows = rows(problem, host, slots);
    requirePlaces(problem, host, slots, rows);
    // A row was found among the slots, and a file without a line has none.
    var line = requireNonNull(slots.line());

    var corners = new ArrayList<Position>();
    for (Anchor anchor : line.sweep().path()) {
      corners.add(((Anchor.At) anchor).position());
    }
    Ends ends = ends(problem, host, corners, line);
    int from = ends.first();
    int to = ends.last();
    long every = spacing(problem, slots, rows);

    // Only the line's own cells are asked of this walk, which takes no lowering.
    Walk walk = walk(problem, corners, line.sweep().radii(), from, to, problem::lower);
    Map<Position, LoweredCell> laid = lowered(problem, host, slots);
    Set<Position> roadway = Set.of();
    Name faces = Fixtures.FACES.name();
    if (!element.has(faces) || element.choice(faces) == Fixtures.FACES_ROAD) {
      roadway = laneCells(problem, slots.lanes()).orElseGet(() -> roadway(slots, rows, laid, walk));
    }
    Set<Position> columns = columns(roadway);
    var spots = new ArrayList<Spot>();
    for (Row row : rows) {
      for (SolvedSlotPoint point : slots.points(row.slot())) {
        int station = point.station();
        if (station < from || station > to || every > 0 && station % every != 0) {
          continue;
        }
        spots.add(
            new Spot(
                station,
                row.side(),
                across(walk.station(station).at(), walk.station(station).facing(), point.at()),
                point.at(),
                point.facing(),
                false,
                columns.contains(column(walk.station(station).at()))));
      }
    }
    spots.sort(Comparator.comparingInt(Spot::station).thenComparingInt(Spot::side));
    if (spots.isEmpty()) {
      throw refusal(
          problem,
          SLOT,
          "has no place for a part: slot "
              + element.name(SLOT).text()
              + " of "
              + host.text()
              + " has none from station "
              + from
              + " to "
              + to
              + (every > 0 ? " at a multiple of " + every : "")
              + ".");
    }
    Hosted hosted = hosted(slots, laid);
    return new FixtureSpots(
        List.copyOf(corners),
        line.sweep().radii(),
        line.stations(),
        walk.centre(),
        from,
        to,
        List.copyOf(spots),
        hosted.blocks(),
        hosted.cleared(),
        roadway,
        new StopSubject(element.name(), SLOT));
  }

  /// The stretch of a slot's line, from the stations or the positions that the element gives. The
  /// saved line lies at the one height of its sweep, so that is the height a tie between two
  /// stations is judged by, and a tie goes to the lower station.
  private static Ends ends(Problem problem, Name host, List<Position> corners, SolvedLine line) {
    Element element = problem.element();
    StretchEnds.requireOneWayEach(problem);
    List<Position> cells =
        StretchEnds.givesPosition(element)
            ? new Path(corners, line.sweep().radii(), Path.Laying.WALKED)
                .cells(0).stream().map(Path.Cell::at).toList()
            : List.of();

    int end = line.stations() - 1;
    int from =
        element.has(FROM_AT)
            ? StretchEnds.station(problem, FROM_AT, host, cells)
            : station(problem, FROM, 0, host, end);
    int to =
        element.has(TO_AT)
            ? StretchEnds.station(problem, TO_AT, host, cells)
            : station(problem, TO, end, host, end);
    if (from < to) {
      return new Ends(from, to);
    }
    if (StretchEnds.givesPosition(element)) {
      throw StretchEnds.unordered(problem, host, from, to, problem.bounds());
    }
    throw refusal(
        problem,
        element.has(FROM) ? FROM : TO,
        "needs a from below its to, not " + from + " and " + to + ".");
  }

  /// Refuses what has no meaning beside `slot`, so that nothing written is dropped without a word.
  private static void requireSlotAlone(Problem problem) {
    Element element = problem.element();
    if (element.has(PATH)) {
      throw refusal(
          problem,
          SLOT,
          "has slot beside path. A slot is one of the element in carries, so leave path out.");
    }
    if (!element.has(CARRIES)) {
      throw refusal(
          problem,
          SLOT,
          "has a slot and no carries. Name in carries the structure whose slot it is.");
    }
    for (Member member :
        List.of(
            Fixtures.SIDE, Fixtures.OFFSET, StructureMembers.RADIUS, StructureMembers.MAX_GRADE)) {
      if (element.has(member.name())) {
        throw refusal(
            problem,
            member.name(),
            "has "
                + member.name().text()
                + " beside slot. A slot says where its places are, so leave "
                + member.name().text()
                + " out.");
      }
    }
  }

  /// The slots of the host's solved file.
  private static HostSlots slots(Problem problem, Name host) {
    Element named = problem.named(host);
    String none =
        " has no slots, since it has no solved file of them. Leave slot out and place the parts"
            + " with side and offset.";
    HostSlots slots;
    try {
      slots = HostSlots.read(named.dataFile(SOLVED));
    } catch (IllegalArgumentException undeclared) {
      throw refusal(problem, SLOT, "names a slot of " + host.text() + ", which" + none);
    } catch (IllegalStateException unsolved) {
      throw refusal(
          problem,
          CARRIES,
          "carries " + host.text() + ", which is not solved. Solve " + host.text() + " first.");
    } catch (LoweringRefusal unreadable) {
      throw unreadable(problem, host);
    }
    return slots;
  }

  /// The host's slot of the name, or the two sides of a slot that the host has on each side.
  private static List<Row> rows(Problem problem, Name host, HostSlots slots) {
    String wanted = problem.element().name(SLOT).text();
    var names = new ArrayList<String>();
    var exact = new ArrayList<Row>();
    var sides = new ArrayList<Row>();
    List<Slot> all = slots.slots();
    for (int i = 0; i < all.size(); i++) {
      String name = all.get(i).name().text();
      names.add(name);
      int side =
          name.endsWith("_left")
              ? SolvedSupport.LEFT
              : name.endsWith("_right") ? SolvedSupport.RIGHT : SolvedSupport.CENTER;
      if (name.equals(wanted)) {
        exact.add(new Row(i, side));
      } else if (name.equals(wanted + "_left") || name.equals(wanted + "_right")) {
        sides.add(new Row(i, side));
      }
    }
    List<Row> rows = exact.isEmpty() ? sides : exact;
    if (rows.isEmpty()) {
      names.sort(Comparator.naturalOrder());
      throw refusal(
          problem,
          SLOT,
          "names slot "
              + wanted
              + ", which "
              + host.text()
              + (names.isEmpty()
                  ? " does not have. It has no slots."
                  : " does not have. Its slots are " + String.join(", ", names) + "."));
    }
    return rows;
  }

  /// Refuses a slot that has no place left, as of a road that a crossing took the whole width of.
  /// One side of a slot that the host has on each side may be empty.
  private static void requirePlaces(Problem problem, Name host, HostSlots slots, List<Row> rows) {
    if (rows.stream().anyMatch(row -> !slots.points(row.slot()).isEmpty())) return;

    throw refusal(
        problem,
        SLOT,
        "has no place for a part: slot "
            + problem.element().name(SLOT).text()
            + " of "
            + host.text()
            + " has no places.");
  }

  /// The solved file of the host that a line is carried by, for its lanes and its blocks. A host
  /// that keeps no solved file of this format, or has none yet, says nothing of either.
  private static Optional<HostSlots> saved(Problem problem, Name host) {
    ByteBuffer file;
    try {
      file = problem.named(host).dataFile(SOLVED);
    } catch (IllegalArgumentException | IllegalStateException none) {
      return Optional.empty();
    }
    if (file.remaining() < Integer.BYTES || file.getInt(file.position()) != Solved.MAGIC) {
      return Optional.empty();
    }
    try {
      return Optional.of(HostSlots.read(file));
    } catch (LoweringRefusal unreadable) {
      throw unreadable(problem, host);
    }
  }

  /// The cells of the runs of the lanes, or nothing where a host says nothing of lanes. A run may
  /// be far longer than the site, so only what a part could see of one is kept.
  private static Optional<Set<Position>> laneCells(Problem problem, Optional<List<Box>> lanes) {
    Box site = problem.bounds();
    long seen = Fixtures.MAX_ROAD_WITHIN;
    return lanes.map(runs -> {
      var cells = new TreeSet<Position>();
      for (Box run : runs) {
        Position from = run.min();
        if (from.z() < site.min().z() - seen || from.z() > site.max().z() + seen) continue;

        long last = Math.min(run.max().x(), site.max().x() + seen);
        for (long x = Math.max(from.x(), site.min().x() - seen); x <= last; x++) {
          cells.add(new Position(x, from.y(), from.z()));
        }
      }
      return cells;
    });
  }

  private static Set<Position> columns(Set<Position> cells) {
    return cells.stream().map(FixtureSpots::column).collect(Collectors.toSet());
  }

  private static Refusal unreadable(Problem problem, Name host) {
    return refusal(
        problem,
        CARRIES,
        "cannot read the solved file of " + host.text() + ". Solve " + host.text() + " again.");
  }

  /// The spacing that `every` asks for, or 0 for every place of the slot.
  private static long spacing(Problem problem, HostSlots slots, List<Row> rows) {
    Element element = problem.element();
    if (!element.has(EVERY)) {
      return 0;
    }
    long every = element.integer(EVERY);
    requireEvery(problem, every);
    for (Row row : rows) {
      // A side without a place asks for no spacing.
      Slot slot = slots.slots().get(row.slot());
      if (!slots.points(row.slot()).isEmpty() && every % slot.every() != 0) {
        throw refusal(
            problem,
            EVERY,
            "needs an every that is a multiple of "
                + slot.every()
                + ", the spacing of slot "
                + slot.name().text()
                + ", not "
                + every
                + ".");
      }
    }
    return every;
  }

  private static void requireEvery(Problem problem, long every) {
    if (every < 1 || every > Solved.MAX_STATIONS) {
      throw refusal(
          problem,
          EVERY,
          "needs an every from 1 to " + Solved.MAX_STATIONS + ", not " + every + ".");
    }
  }

  private static int station(Problem problem, Name member, int otherwise, Name host, int end) {
    Element element = problem.element();
    if (!element.has(member)) {
      return otherwise;
    }
    long station = element.integer(member);
    if (station < 0 || station > end) {
      throw refusal(
          problem,
          member,
          "has "
              + member.text()
              + " at station "
              + station
              + ", but the line of "
              + host.text()
              + " has stations 0 to "
              + end
              + ".");
    }
    return (int) station;
  }

  private static Map<Position, LoweredCell> lowered(Problem problem, Name host, HostSlots slots) {
    Lowering lowering = problem.lower(slots.forms());
    if (!(lowering instanceof Lowered lowered)) {
      throw refusal(
          problem,
          CARRIES,
          "cannot work out the blocks of " + host.text() + ". Solve " + host.text() + " again.");
    }
    return lowered.cells();
  }

  /// The blocks that the host sets, by their cells.
  private static Map<Position, BlockState> blocks(Map<Position, LoweredCell> laid) {
    var cells = new HashMap<Position, BlockState>();
    laid.forEach((at, cell) -> {
      if (!SupportBlocks.AIR.contains(cell.state().block())) {
        cells.put(at, cell.state());
      }
    });
    return Collections.unmodifiableMap(new TreeMap<>(cells));
  }

  /// The surface of the roadway of a host: that of the road it carries, over the stations it
  /// covers, or else its own deck between the edges. The columns of the slot's places are none of
  /// it, so that a part stands beside the roadway on a deck with no wall too.
  private static Set<Position> roadway(
      HostSlots slots, List<Row> rows, Map<Position, LoweredCell> laid, Walk walk) {
    var roadway = new HashSet<Position>();
    for (Box box : slots.carried()) {
      for (long x = box.min().x(); x <= box.max().x(); x++) {
        for (long z = box.min().z(); z <= box.max().z(); z++) {
          roadway.add(new Position(x, box.max().y(), z));
        }
      }
    }
    if (slots.carried().isEmpty()) {
      roadway.addAll(deck(laid, walk));
    }

    var places = new HashSet<Position>();
    for (Row row : rows) {
      for (SolvedSlotPoint point : slots.points(row.slot())) {
        places.add(column(point.at()));
      }
    }
    roadway.removeIf(at -> places.contains(column(at)));
    return Collections.unmodifiableSet(new TreeSet<>(roadway));
  }

  /// The surface of a host's own deck that no edge stands on and that can be reached from the line
  /// without crossing an edge, so a walkway outside a wall is none of it. On each side of each
  /// station the way starts at the first such block straight across, so that a barrier on the line
  /// has the deck on both its sides.
  private static Set<Position> deck(Map<Position, LoweredCell> laid, Walk walk) {
    var open = new HashSet<Position>();
    var columns = new HashMap<Position, List<Position>>();
    laid.forEach((at, cell) -> {
      if (isOf(cell, SpatialClass.SURFACE) && !underAnEdge(laid, at)) {
        open.add(at);
        columns.computeIfAbsent(column(at), _ -> new ArrayList<>()).add(at);
      }
    });

    if (columns.isEmpty()) {
      return Set.of();
    }

    var reached = new HashSet<Position>();
    for (int station = 0; station < walk.stations(); station++) {
      for (int side : new int[] {-1, 1}) {
        reached.addAll(firstAcross(columns, walk.station(station), side));
      }
    }
    var next = new ArrayDeque<>(reached);
    while (!next.isEmpty()) {
      for (Position beside : beside(next.remove())) {
        if (open.contains(beside) && reached.add(beside)) {
          next.add(beside);
        }
      }
    }
    return reached;
  }

  /// The blocks of the first column that has any, going from a station's cell to one side of it.
  private static List<Position> firstAcross(
      Map<Position, List<Position>> columns, Path.Cell station, int side) {
    Position ahead = Walk.step(station.facing());
    for (int across = 0; across <= Solved.MAX_OFFSET; across++) {
      var column =
          new Position(
              station.at().x() - side * across * ahead.z(),
              0,
              station.at().z() + side * across * ahead.x());
      if (columns.containsKey(column)) {
        return columns.get(column);
      }
    }
    return List.of();
  }

  /// The cells next to a block: one over along x or z, level with it or a step up or down.
  private static List<Position> beside(Position at) {
    var beside = new ArrayList<Position>();
    for (long up = -1; up <= 1; up++) {
      for (Side side : List.of(Side.NORTH, Side.SOUTH, Side.EAST, Side.WEST)) {
        Position step = Walk.step(side);
        beside.add(new Position(at.x() + step.x(), at.y() + up, at.z() + step.z()));
      }
    }
    return beside;
  }

  /// Whether an edge stands on a block, right on it or on more of the structure's blocks on it: at
  /// a step, an edge's column has more than one block of the deck under it.
  private static boolean underAnEdge(Map<Position, LoweredCell> laid, Position at) {
    Position up = new Position(at.x(), at.y() + 1, at.z());
    while (laid.containsKey(up) && !isOf(laid.get(up), SpatialClass.EDGE)) {
      up = new Position(up.x(), up.y() + 1, up.z());
    }
    return laid.containsKey(up);
  }

  private static boolean isOf(LoweredCell cell, SpatialClass spatial) {
    return cell != null
        && cell.part().filter(part -> part.role().spatialClass() == spatial).isPresent();
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  private static Walk walk(
      Problem problem,
      List<Position> corners,
      List<Long> radii,
      int first,
      int last,
      Function<List<Form>, Lowering> lower) {
    var stone = new BlockState("minecraft:stone", Map.of());
    Part probe = Part.of(StructureRoles.FIXTURE, Fixtures.PART_TAG, stone);
    return new Walk(corners, radii, lower, probe, first, last);
  }

  private static List<Position> flat(List<Position> corners) {
    long base = corners.getFirst().y();
    return corners.stream().map(at -> new Position(at.x(), base, at.z())).toList();
  }

  /// How far a cell lies to the right of a station's cell. The right of a facing is `(-z, x)`.
  private static int across(Position station, Side facing, Position at) {
    Position ahead = Walk.step(facing);
    long across = (at.z() - station.z()) * ahead.x() - (at.x() - station.x()) * ahead.z();
    return (int) Math.max(-Solved.MAX_OFFSET, Math.min(Solved.MAX_OFFSET, across));
  }

  static Refusal refusal(Problem problem, Name member, String words) {
    Element element = problem.element();
    return new Refusal("The element " + element.name().text() + " " + words, problem.bounds())
        .at(new StopSubject(element.name(), member));
  }
}
