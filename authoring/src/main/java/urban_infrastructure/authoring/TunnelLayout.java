package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.SolvedCell;

/// A tunnel's clear space, its lining, ribs and portals. A clear space sits on the line: its floor
/// is the block above the line's height, which is where a deck's surface is.
final class TunnelLayout {
  private final Frame frame;
  private final TypeSpec.Tunnel tunnel;
  private final long height;
  private final long deep;
  private final TunnelEnds ends;
  private final int firstInside;
  private final int lastInside;
  private final List<Integer> rings = new ArrayList<>();
  private @Nullable Part rib;

  /// The portal face and the cells of it that no section of the sweep reaches on a slant.
  private final Set<Position> rim = new HashSet<>();

  private final List<Gap> gaps = new ArrayList<>();

  private final Set<Position> sides = new LinkedHashSet<>();

  /// The front of each opening, before the clear space and the way in give its floor height.
  private final List<Sill> sills = new ArrayList<>();

  /// Lining that can show at the feet of the jambs, without changing the sweep.
  private final Map<Position, Part> jambs = new LinkedHashMap<>();

  private record Sill(
      Position column, int station, boolean over, Part part, Position inward, boolean lined) {}

  /// The actual floor and roof courses at each mouth, before the sweep gives up any cells.
  private final Map<Integer, List<Columns.Span>> courses = new TreeMap<>();

  /// A column skipped by the sweep. A wing needs bearing only where the opening leaves it free.
  private record Gap(Position column, int station, boolean over, long top, Part part) {}

  /// The portals that were built, in the order of their ends.
  private final List<Built> built = new ArrayList<>();

  /// The blocks of the way in at the near end and at the far one.
  private Optional<TunnelMouth.Way> nearWay = Optional.empty();

  private Optional<TunnelMouth.Way> farWay = Optional.empty();

  /// A portal as it was built at one end, with offsets from the line and heights from the line's.
  ///
  /// @param station the station of the line it stands at
  /// @param sign -1 at the near end and 1 at the far one
  /// @param inside the outermost offsets of the lining
  /// @param across the outermost offsets of the portal
  /// @param top the height of its highest block
  /// @param slant the front it has where the line leaves it at a slant
  private record Built(
      int station,
      int sign,
      Around inside,
      Around across,
      long top,
      Optional<TunnelMouth.Slant> slant) {
    Optional<TunnelFront> front() {
      return slant.flatMap(TunnelMouth.Slant::front);
    }
  }

  /// A rectangle of a cross-section, with heights from the line's.
  private record Around(long left, long right, long bottom, long top) {}

  /// What a front of its own shape may not reach into.
  private final TunnelRoom room;

  private TunnelLayout(Frame frame, long height, long deep, TunnelEnds ends, TunnelRoom room) {
    this.room = room;
    this.frame = frame;
    this.tunnel = frame.spec.requiredTunnel();
    this.height = height;
    this.deep = deep;
    this.ends = ends;
    int thick = tunnel.portals() ? Math.toIntExact(tunnel.portalLong()) : 0;
    firstInside = frame.first + (ends.near() ? thick : 0);
    lastInside = frame.last() - (ends.far() ? thick : 0);
  }

  /// Sets the outermost columns of the structure to those of the clear space, which holds the whole
  /// of a carried deck.
  ///
  /// @param ends the ends that get the type's portal
  /// @param room what stands round the mouths
  static TunnelLayout of(Frame frame, TunnelEnds ends, TunnelRoom room) {
    TypeSpec.Tunnel tunnel = frame.spec.requiredTunnel();
    long deep = 0;
    OptionalLong width = tunnel.clearWidth();
    if (frame.request.deck() instanceof TypeDeck.Carried carried) {
      deep = carried.deep();
      width = width.isPresent() ? width : OptionalLong.of(carried.width());
      DeckLayout.reserveHost(frame, carried);
    }
    if (width.isEmpty()) {
      throw frame.stop(
          "clear_width", -1, "clear_width", "a tunnel with a path of its own needs clear_width");
    }
    frame.left = -((width.getAsLong() - 1) / 2);
    frame.right = width.getAsLong() / 2;
    if (frame.request.deck() instanceof TypeDeck.Carried carried
        && narrower(frame.left, frame.right, carried.width())) {
      throw frame.stop(
          "clear_width",
          -1,
          "clear_width",
          "clear_width is "
              + width.getAsLong()
              + ", narrower than the "
              + carried.width()
              + " of the deck it carries. Widen it, or leave clear_width out so that it takes the"
              + " deck's width");
    }
    return new TunnelLayout(frame, tunnel.clearHeight(), deep, ends, room);
  }

  /// Whether a deck of an odd width, centered on the line, sticks out of a space on either side.
  private static boolean narrower(long left, long right, long deck) {
    return left > -(deck / 2) || right < deck / 2;
  }

  long floor(int station) {
    return frame.line(station) + 1;
  }

  long crown(int station) {
    return frame.line(station) + height;
  }

  boolean clear(long across, int station, long at) {
    return station >= frame.first
        && station <= frame.last()
        && across >= frame.left
        && across <= frame.right
        && at >= floor(station)
        && at <= crown(station);
  }

  /// The blocks of the clear space, which nothing of the tunnel takes. They are read from the
  /// Engine's lowering, which also fills the holes beside a bend between offsets side by side.
  List<Position> space() {
    return space(frame.first, frame.last());
  }

  /// The blocks of the clear space of the stations from one to another, at the Engine's lowering.
  private List<Position> space(int from, int to) {
    var space = new Columns();
    var stone = new BlockState("minecraft:stone", Map.of());
    Part part = Part.of(frame.request.roles().body(), PartClasses.tag(PartClasses.LINING), stone);
    for (int station = from; station <= to; station++) {
      for (long across = frame.left; across <= frame.right; across++) {
        int bottom = Math.toIntExact(floor(station));
        int top = Math.toIntExact(crown(station));
        space.claim(across, station, bottom, top, part, PartClasses.LINING, null);
      }
    }
    var sweep = Emitter.sweep(frame, space, from, to, List.of(), List.of());
    if (frame.request.lower().apply(List.of(sweep)) instanceof Lowered lowered) {
      return lowered.cells().keySet().stream()
          .sorted(
              Comparator.comparingLong(Position::y)
                  .thenComparingLong(Position::z)
                  .thenComparingLong(Position::x))
          .toList();
    }
    throw frame.stop(
        "clear_height", -1, "clear_height", "the clear space reaches outside the assembly");
  }

  /// Leaves each mouth its way in: what is clear space on the line just past an open end takes no
  /// lining, portal or closing block, though on a bend or a slant those of the end reach it.
  ///
  /// @param clear the blocks of the clear space
  void leaveTheWayIn(List<Position> clear) {
    var taken = new HashSet<Position>(clear);
    if (ends.near() && frame.first > 0) {
      nearWay = Optional.of(way(-1, taken));
    }
    if (ends.far() && frame.last() < frame.request.line().stations().size() - 1) {
      farWay = Optional.of(way(1, taken));
    }
    finishSills(taken);
  }

  /// Finds the columns of a carried road past the ends that are the tunnel's sides beside a front.
  /// The reservation for the road and the check that it gets out both go by these.
  ///
  /// @param past the deck of the road just past each end, at the height of its nearest station
  Set<Position> sides(List<Position> past) {
    List<Position> stations = frame.request.line().stations();
    var firstStations = HostLine.firstStations(stations, 0, stations.size() - 1);
    var open = new TunnelPortalShape.Offsets(frame.left, frame.right);
    for (Position at : past) {
      var column = new Position(at.x(), 0, at.z());
      int station = HostLine.nearest(column, firstStations);
      var front = front(station < frame.first ? -1 : 1);
      if (front.isPresent() && front.get().side(column, stations.get(station), open)) {
        sides.add(column);
      }
    }
    return sides;
  }

  /// The columns that [#sides] found, none before it ran.
  Set<Position> sides() {
    return sides;
  }

  /// Lay the way from the station just outside an open end to the limit of the clear width, clipped
  /// to the line. Keep those exact stations for a survey of a returning line.
  TunnelMouth.Way way(int sign, Set<Position> taken) {
    int reach = Closing.reach(frame.right - frame.left + 1);
    int station = sign < 0 ? frame.first : frame.last();
    int end = Math.clamp(station + sign * reach, 0, frame.request.line().stations().size() - 1);
    int first = Math.min(station + sign, end);
    int last = Math.max(station + sign, end);
    var cells = new LinkedHashSet<>(space(first, last));
    front(sign).ifPresent(front -> openAhead(front, station, reach, cells));
    cells.removeAll(taken);
    frame.reserved.addAll(cells);
    return new TunnelMouth.Way(new StretchEnds.Stations(first, last), cells);
  }

  /// The box that the clear space and the rows of a carried deck make, which the first layer goes
  /// round.
  private Around inner() {
    return new Around(frame.left, frame.right, 1 - deep, height);
  }

  void build() {
    Around outer =
        frame.request.choices().lining().isPresent()
            ? section(frame.request.choices().lining().get())
            : layers();
    if (!ends.near() && !ends.far()) {
      ribs();
      return;
    }
    if (tunnel.portalSection().isPresent()) {
      drawnPortals(tunnel.portalSection().get(), outer);
    } else if (tunnel.portalForm() == TypeSpec.Portal.FLUSH) {
      mouthsAlone(outer);
    } else {
      Part part =
          frame.structural(
              tunnel.portal().orElse(tunnel.lining().getFirst().part()),
              PartClasses.PORTAL,
              "portal",
              -1,
              "portal");
      var across =
          new Around(
              outer.left() - tunnel.portalOut(),
              outer.right() + tunnel.portalOut(),
              outer.bottom(),
              outer.top() + tunnel.portalUp());
      if (ends.near()) {
        built.add(mouthPortal(frame.first, -1, outer, across, part));
      }
      if (ends.far()) {
        built.add(mouthPortal(frame.last(), 1, outer, across, part));
      }
    }
    ribs();
  }

  /// A portal takes its own stations out of the row of ribs and lights. A flush end takes none.
  boolean inside(int station) {
    return station >= firstInside && station <= lastInside;
  }

  boolean hasRim() {
    return !rim.isEmpty();
  }

  boolean onRim(Position at) {
    return rim.contains(at);
  }

  /// A slant or a bend can give two stations the same block. The portal keeps the rim even where an
  /// interior station reaches it. Set the free blocks of a shared stretch alone.
  boolean shared(long across, int station, long height, Part part, int rank) {
    if (rim.isEmpty()) {
      return false;
    }
    List<Position> blocks = frame.blocks(across, station, height);
    if (blocks.stream().noneMatch(rim::contains)) {
      return false;
    }
    var held = new Spare.Held(rank, across, part);
    for (Position at : blocks) {
      if (!rim.contains(at)) {
        frame.loose.merge(at, held, Spare::winner);
      }
    }
    return true;
  }

  /// Takes note of the open ends of a flush type, which builds nothing there but has an approach.
  private void mouthsAlone(Around outer) {
    if (ends.near()) {
      built.add(new Built(frame.first, -1, outer, outer, outer.top(), Optional.empty()));
    }
    if (ends.far()) {
      built.add(new Built(frame.last(), 1, outer, outer, outer.top(), Optional.empty()));
    }
  }

  /// The portals that were built, for the check and for what the tunnel asks of an earthwork.
  List<TunnelMouth> mouths() {
    var mouths = new ArrayList<TunnelMouth>();
    for (Built portal : built) {
      // The way out of the station, a block along x, z or both.
      Position out = TunnelPortals.out(frame.request.line(), portal.station(), portal.sign());
      var mouth = new LinkedHashSet<Position>();
      for (long at = frame.left; at <= frame.right; at++) {
        for (Position block : frame.walk.stretch(at, portal.station())) {
          for (long up = floor(portal.station()); up <= crown(portal.station()); up++) {
            long y = frame.world(up);
            mouth.add(new Position(block.x(), y, block.z()));
            mouth.add(new Position(block.x() + out.x(), y, block.z() + out.z()));
          }
        }
      }
      portal.front().ifPresent(front -> mouthOf(front, portal.station(), mouth, true));
      // The cross section of the station reaches into the jambs of a front, which are no opening.
      Set<Position> jambs = jambs();
      mouth.removeIf(at -> jambs.contains(new Position(at.x(), 0, at.z())));
      mouths.add(
          new TunnelMouth(
              portal.station(),
              portal.sign(),
              portal.inside().left(),
              portal.inside().right(),
              portal.across().left(),
              portal.across().right(),
              portal.inside().top(),
              mouth,
              portal.sign() < 0 ? nearWay : farWay,
              portal.slant()));
    }
    return mouths;
  }

  private Around layers() {
    Around box = inner();
    boolean roof = false;
    boolean walls = false;
    boolean floor = false;
    for (int i = 0; i < tunnel.lining().size(); i++) {
      TypeSpec.Layer layer = tunnel.lining().get(i);
      int rank = PartClasses.LINING - i;
      Part part = frame.structural(layer.part(), rank, "lining", i, "part");
      boolean top = layer.where() == TypeSpec.Sides.ALL || layer.where() == TypeSpec.Sides.ROOF;
      boolean sides = layer.where() == TypeSpec.Sides.ALL || layer.where() == TypeSpec.Sides.WALLS;
      boolean bottom = layer.where() == TypeSpec.Sides.ALL || layer.where() == TypeSpec.Sides.FLOOR;
      long wider = sides ? 1 : 0;
      for (int station = frame.first; station <= frame.last(); station++) {
        if (top) {
          row(station, box.left() - wider, box.right() + wider, box.top() + 1, part, rank);
        }
        if (bottom) {
          row(station, box.left() - wider, box.right() + wider, box.bottom() - 1, part, rank);
        }
        if (sides) {
          column(station, box.left() - 1, box.bottom(), box.top(), part, rank);
          column(station, box.right() + 1, box.bottom(), box.top(), part, rank);
        }
      }
      box =
          new Around(
              box.left() - wider,
              box.right() + wider,
              box.bottom() - (bottom ? 1 : 0),
              box.top() + (top ? 1 : 0));
      roof |= top;
      walls |= sides;
      floor |= bottom;
    }
    if (!(roof && walls && floor)) {
      throw frame.stop("lining", -1, "lining", "the layers together do not cover all four sides");
    }
    underfill();
    return box;
  }

  /// Gives the first layer of the floor the rows of the host's deck and whatever lies between them
  /// and the clear space. The host's own blocks are given up later, and what is left is what lies
  /// beside a deck narrower than the clear space, or under the floor where the host's line climbs.
  private void underfill() {
    if (deep == 0) {
      return;
    }
    int i = innermost(TypeSpec.Sides.FLOOR);
    int rank = PartClasses.LINING - i;
    Part part = frame.structural(tunnel.lining().get(i).part(), rank, "lining", i, "part");
    Around box = inner();
    for (int station = frame.first; station <= frame.last(); station++) {
      for (long across = box.left(); across <= box.right(); across++) {
        long bottom = 1 - deep;
        for (Position at : frame.walk.stretch(across, station)) {
          Long surface = frame.hostColumns.get(new Position(at.x(), 0, at.z()));
          if (surface != null) {
            bottom = Math.min(bottom, surface + 1 - frame.line(station));
          }
        }
        column(station, across, bottom, 0, part, rank);
      }
    }
  }

  /// The place in the lining of the innermost layer that covers a side.
  private int innermost(TypeSpec.Sides side) {
    int i = 0;
    while (tunnel.lining().get(i).where() != TypeSpec.Sides.ALL
        && tunnel.lining().get(i).where() != side) {
      i++;
    }
    return i;
  }

  /// The part of a single lining cell on a side: that of the innermost layer there, or of the
  /// nearest cell there of the section that draws the lining, as it is built at the station the
  /// cell is nearest.
  Part closing(TypeSpec.Sides side, int station) {
    var section = frame.request.choices().lining();
    if (section.isEmpty()) {
      int i = innermost(side);
      return frame.structural(
          tunnel.lining().get(i).part(), PartClasses.LINING - i, "lining", i, "part");
    }
    List<Section> grid = lining(section.get(), station);
    return grid.stream()
        .filter(cell -> on(side, cell))
        .min(
            Comparator.comparingLong((Section cell) -> away(side, cell))
                .thenComparingLong(cell -> Math.abs(cell.across())))
        .orElse(grid.getFirst())
        .part();
  }

  /// Whether a cell of a drawn lining is on a side of the clear space.
  private boolean on(TypeSpec.Sides side, Section cell) {
    return switch (side) {
      case FLOOR -> cell.toUp() < 1;
      case ROOF -> cell.up() > height;
      case WALLS, ALL -> cell.across() < frame.left || cell.across() > frame.right;
    };
  }

  private long away(TypeSpec.Sides side, Section cell) {
    return switch (side) {
      case FLOOR -> 1 - cell.toUp();
      case ROOF -> cell.up() - height;
      case WALLS, ALL -> Math.max(frame.left - cell.across(), cell.across() - frame.right);
    };
  }

  private void row(int station, long from, long to, long at, Part part, int rank) {
    for (long across = from; across <= to; across++) {
      column(station, across, at, at, part, rank);
    }
  }

  private void column(int station, long across, long from, long to, Part part, int rank) {
    long line = frame.line(station);
    frame.columns.claim(
        across,
        station,
        Math.toIntExact(line + from),
        Math.toIntExact(line + to),
        part,
        rank,
        null);
  }

  /// Draws the lining from a section of the kit, whose `at` cell is on the line.
  private Around section(Name name) {
    int rank = PartClasses.LINING;
    List<Section> grid = lining(name, frame.first);
    long left = frame.left;
    long right = frame.right;
    long bottom = 1;
    long top = height;
    for (Section cell : grid) {
      left = Math.min(left, cell.across());
      right = Math.max(right, cell.across());
      bottom = Math.min(bottom, cell.up());
      top = Math.max(top, cell.toUp());
      if (overClear(cell)) {
        requireHolds(name, grid);
        throw taken(name, "lining");
      }
    }
    // The cells stand where the first station has them, and their blocks turn with the line.
    for (int station = frame.first; station <= frame.last(); station++) {
      for (Section cell : lining(name, station)) {
        column(station, cell.across(), cell.up(), cell.toUp(), cell.part(), rank);
      }
    }
    return new Around(left, right, bottom, top);
  }

  private List<Section> lining(Name name, int station) {
    return frame.drawn(name, station, PartClasses.LINING, "lining", -1, "lining");
  }

  /// Stops a drawn lining that has, in a row of the clear height, a block on each side with less
  /// between the two than the deck it carries. A row with a block at the middle is a roof or a
  /// floor and says no width.
  private void requireHolds(Name name, List<Section> grid) {
    if (!(frame.request.deck() instanceof TypeDeck.Carried carried)) {
      return;
    }
    long inside = Long.MAX_VALUE;
    for (long at = 1; at <= height; at++) {
      long row = at;
      long[] blocks =
          grid.stream()
              .filter(cell -> cell.up() <= row && cell.toUp() >= row)
              .mapToLong(Section::across)
              .toArray();
      var left = Arrays.stream(blocks).filter(across -> across < 0).max();
      var right = Arrays.stream(blocks).filter(across -> across > 0).min();
      if (Arrays.stream(blocks).noneMatch(across -> across == 0)
          && left.isPresent()
          && right.isPresent()
          && narrower(left.getAsLong() + 1, right.getAsLong() - 1, carried.width())) {
        inside = Math.min(inside, right.getAsLong() - left.getAsLong() - 1);
      }
    }
    if (inside == Long.MAX_VALUE) {
      return;
    }
    throw frame.stop(
        "lining",
        -1,
        "lining",
        "section "
            + name.text()
            + " of the kit is "
            + inside
            + " wide inside, narrower than the "
            + carried.width()
            + " of the deck it carries. Widen it");
  }

  /// A ring in the place of the first layer at each rib.
  private void ribs() {
    if (tunnel.rib().isEmpty()) {
      return;
    }
    rib = frame.structural(tunnel.rib().get(), PartClasses.RIB, "rib", -1, "rib");
    Around box = inner();
    long thick = tunnel.ribLong();
    requireRoom(thick);
    int length = lastInside - firstInside;
    if (thick > length + 1) {
      return;
    }
    boolean straight = straight();
    for (long from : Places.even(length, tunnel.ribEvery(), thick)) {
      for (long k = from; k < from + thick; k++) {
        int station = firstInside + (int) k;
        if (!straight) {
          rings.add(station);
        }
        for (long across = box.left() - 1; across <= box.right() + 1; across++) {
          ribCell(across, station, box.bottom() - 1, TypeSpec.Sides.FLOOR, straight);
          ribCell(across, station, box.top() + 1, TypeSpec.Sides.ROOF, straight);
        }
        for (long up = box.bottom(); up <= box.top(); up++) {
          ribCell(box.left() - 1, station, up, TypeSpec.Sides.WALLS, straight);
          ribCell(box.right() + 1, station, up, TypeSpec.Sides.WALLS, straight);
        }
      }
    }
  }

  /// A straight run along either axis already has a single row per station.
  private boolean straight() {
    var stations = frame.request.line().stations();
    Position first = stations.get(frame.first);
    var built = stations.subList(frame.first, frame.last() + 1);
    return built.stream().allMatch(at -> at.x() == first.x())
        || built.stream().allMatch(at -> at.z() == first.z());
  }

  /// Keep the original claims, including the stretches that a slot can name. The material is that
  /// of the lining until the finished sweep tells us which individual cells to paint.
  private void ribCell(long across, int station, long up, TypeSpec.Sides side, boolean straight) {
    // Only [#ribs] comes here, once it has the part of a rib.
    Part part = straight ? requireNonNull(rib) : liningAt(across, station, up, side);
    int rank = PartClasses.RIB;
    if (!shared(across, station, frame.line(station) + up, part, rank)) {
      column(station, across, up, up, part, rank);
    }
  }

  private Part liningAt(long across, int station, long up, TypeSpec.Sides side) {
    long height = frame.line(station) + up;
    Part lining =
        frame.columns.at(across, station).stream()
            .filter(span -> span.bottom() <= height && height <= span.top())
            .map(Columns.Span::part)
            .findFirst()
            .orElseGet(() -> closing(side, station));
    return Part.of(lining.role(), PartClasses.tag(PartClasses.RIB - 1), lining.content());
  }

  /// Put the ribs of a slant or bend on the finished lining, after the Engine fills its holes.
  void finishRibs(Form.Sweep sweep, List<SolvedCell> cells, List<Position> clear) {
    if (!rings.isEmpty()) {
      TunnelRibs.lay(frame, sweep, cells, clear, rim, rings, requireNonNull(rib), deep);
    }
  }

  private void requireRoom(long thick) {
    if (thick > frame.length + 1) {
      throw frame.stop(
          "rib_long", -1, "rib_long", "a rib is longer than the tunnel, " + thick + " stations");
    }
  }

  private Built mouthPortal(int station, int sign, Around outer, Around across, Part part) {
    var slant = slant(station, sign, outer, across);
    var built = new Built(station, sign, outer, across, across.top(), slant);
    if (built.front().isPresent()) {
      stand(station, outer, across, part, built.front().get());
    } else {
      portal(station, sign, outer, across, part);
    }
    return built;
  }

  /// The front of a mouth on a slant: a square face for a slight one where it has room, or else a
  /// frame of even width where that has, or else none of its own.
  private Optional<TunnelMouth.Slant> slant(int station, int sign, Around outer, Around across) {
    int inner =
        TunnelFront.inner(station, sign, frame.right - frame.left + 1, frame.first, frame.last());
    StructureLine line = frame.request.line();
    var shape = TunnelFront.slant(line, station, sign);
    if (shape.isEmpty()) {
      return Optional.empty();
    }
    boolean bent = !TunnelFront.stays(line, station, inner, shape.get()::on);
    boolean gentle = TunnelFront.stays(line, station, inner, shape.get()::near);
    if (bent && !(shape.get().square() && gentle)) {
      return Optional.of(new TunnelMouth.Slant(Optional.empty(), Optional.empty(), bent));
    }
    var reach =
        new TunnelFront.Reach(
            station,
            inner,
            new TunnelPortalShape.Offsets(outer.left(), outer.right()),
            new TunnelPortalShape.Offsets(across.left(), across.right()),
            new TunnelPortalShape.Offsets(frame.left, frame.right));
    Optional<String> lack = Optional.empty();
    if (shape.get().square()) {
      var square = TunnelFront.of(shape.get(), true, frame.walk, reach, _ -> false);
      lack = joinedAt(sign).or(() -> met(square, station, sign, outer, across));
      if (lack.isEmpty()) {
        return Optional.of(new TunnelMouth.Slant(Optional.of(square), lack, bent));
      }
    }
    if (bent) {
      return Optional.of(new TunnelMouth.Slant(Optional.empty(), lack, bent));
    }
    var even = TunnelFront.of(shape.get(), false, frame.walk, reach, frame.joined::theirs);
    var none = met(even, station, sign, outer, across);
    return Optional.of(
        none.isPresent()
            ? new TunnelMouth.Slant(Optional.empty(), none, bent)
            : new TunnelMouth.Slant(Optional.of(even), lack, bent));
  }

  /// Whatever begins or ends at a mouth, which a square face would stand across.
  private Optional<String> joinedAt(int sign) {
    return frame.request.joints().stream()
        .filter(joint -> joint.lower() == sign > 0)
        .map(joint -> "reach into " + joint.other())
        .findFirst();
  }

  private Optional<String> met(
      TunnelFront front, int station, int sign, Around outer, Around across) {
    if (room.neighbored(station, sign, Closing.reach(frame.right - frame.left + 1))) {
      return Optional.of("reach into another tunnel");
    }
    long line = frame.line(station);
    long bottom = line + outer.bottom();
    var columns = new LinkedHashMap<Position, Long>();
    front.behind().keySet().forEach(column -> columns.put(column, frame.world(bottom)));
    // A headwall goes down to bearing, which in a dip is far under its floor.
    for (Position column : front.face().keySet()) {
      long foot = bottom;
      if (tunnel.portalForm() == TypeSpec.Portal.HEADWALL) {
        OptionalLong found = bearing(column, bottom);
        foot = found.isPresent() ? Math.min(bottom, found.getAsLong() - frame.base + 1) : bottom;
      }
      columns.put(column, frame.world(foot));
    }
    var opening = new LinkedHashSet<Position>();
    mouthOf(front, station, opening, false);
    outOf(front, station, Closing.reach(frame.right - frame.left + 1), opening);
    return room.met(frame.request, columns, frame.world(line + across.top()), opening);
  }

  /// Sets the columns of a front and of the lining behind it one by one, since no section of the
  /// sweep reaches ahead of the end of its line.
  private void stand(int station, Around outer, Around across, Part part, TunnelFront front) {
    long line = frame.line(station);
    front
        .behind()
        .forEach((column, offset) -> {
          for (Columns.Span span : lining(offset, station)) {
            for (long up = span.bottom(); up <= span.top(); up++) {
              hold(column, up, PartClasses.LINING, offset, span.part());
            }
          }
        });

    frame.fronted.addAll(front.face().keySet());
    frame.fronts.put(front.shape().sign(), front);
    front
        .face()
        .forEach((column, over) -> frontColumn(station, outer, across, part, front, column, over));
    if (frame.request.deck() instanceof TypeDeck.Bare) {
      // A wing beside the lining has nothing behind it, and a course run inward from there would
      // cross open ground to reach the lining.
      sill(
          station,
          front.shape().out(),
          front.face(),
          part,
          column -> {
            long offset = front.shape().offset(column);
            return offset >= outer.left() && offset <= outer.right();
          });
    }
  }

  /// Sets one column of a front, but for the opening where it is `over` it.
  private void frontColumn(
      int station,
      Around outer,
      Around across,
      Part part,
      TunnelFront front,
      Position column,
      boolean over) {
    long line = frame.line(station);
    long offset = front.shape().offset(column);
    List<Columns.Span> spans =
        offset < outer.left() || offset > outer.right() ? List.of() : lining(offset, station);
    long bottom = line + outer.bottom();
    if (tunnel.portalForm() == TypeSpec.Portal.HEADWALL) {
      bottom = founded(column, station, bottom, "the headwall");
    }
    // The lintel and the jambs of a frame are of the portal's part over their whole height. A
    // square face shows the lining where it stands behind the opening.
    long roofed = front.square() ? Long.MAX_VALUE : over ? crown(station) : floor(station) - 1;
    for (long up = bottom; up <= line + across.top(); up++) {
      if (over && up >= floor(station) && up <= crown(station)) {
        continue;
      }
      hold(column, up, PartClasses.RIB + 1, offset, up > roofed ? part : at(spans, up, part));
    }
    if (over) {
      rim.add(new Position(column.x(), frame.world(line), column.z()));
    }
    for (long up = over ? crown(station) + 1 : line; up <= line + across.top(); up++) {
      rim.add(new Position(column.x(), frame.world(up), column.z()));
    }
  }

  private List<Columns.Span> lining(long across, int station) {
    return frame.columns.at(across, station).stream()
        .filter(span -> span.rank() <= PartClasses.LINING && span.rank() > PartClasses.PORTAL)
        .toList();
  }

  private static Part at(List<Columns.Span> spans, long up, Part otherwise) {
    return spans.stream()
        .filter(span -> span.bottom() <= up && up <= span.top())
        .map(Columns.Span::part)
        .findFirst()
        .orElse(otherwise);
  }

  private void hold(Position column, long up, int rank, long across, Part part) {
    var at = new Position(column.x(), frame.world(up), column.z());
    frame.loose.put(at, new Spare.Held(rank, across, part));
  }

  private Optional<TunnelFront> front(int sign) {
    return built.stream().filter(portal -> portal.sign() == sign).findFirst().flatMap(Built::front);
  }

  /// The clear space with what the fronts add to it, ahead of the stations of the line, and without
  /// their jambs. The Engine's filling between offsets gives the clear space columns beside an
  /// opening, where a front would be left with a hole and lining standing ahead of it.
  ///
  /// @param clear the blocks of the clear space of the stations
  List<Position> withTheFronts(List<Position> clear) {
    if (built.stream().allMatch(portal -> portal.front().isEmpty())) {
      return clear;
    }
    var all = new LinkedHashSet<>(clear);
    for (Built portal : built) {
      portal.front().ifPresent(front -> mouthOf(front, portal.station(), all, false));
    }
    var jambs = new HashSet<Position>();
    built.forEach(portal -> portal.front().ifPresent(front -> jambs.addAll(front.jambs())));
    all.removeIf(at -> jambs.contains(new Position(at.x(), 0, at.z())));
    return List.copyOf(all);
  }

  /// The clear cells that a front adds, with a block out of each of its opening where `out`.
  private void mouthOf(TunnelFront front, int station, Set<Position> cells, boolean out) {
    var columns = new LinkedHashSet<>(front.behind().keySet());
    columns.addAll(front.face().keySet());
    Position step = front.shape().out();
    for (Position column : columns) {
      boolean open = front.shape().within(column, frame.left, frame.right);
      for (long up = floor(station); open && up <= crown(station); up++) {
        long y = frame.world(up);
        cells.add(new Position(column.x(), y, column.z()));
        if (out && front.face().containsKey(column)) {
          cells.add(new Position(column.x() + step.x(), y, column.z() + step.z()));
        }
      }
    }
  }

  /// Makes the way in to a front of its own shape: what the stations past the end reach behind it
  /// and beside the clear width is none of the way, and what lies straight out of its opening is.
  /// Within the clear width the way goes on behind the front, where the lining of the stations
  /// inside would stand in it. Each station's cell strays from the line, so the far end of a short
  /// tunnel may count a column beside the opening of the near one to its clear width. Behind the
  /// front the way is only as high as the mouth: where the line climbs, a station past the end
  /// reaches into the roof, and ground would hang there over the road.
  private void openAhead(TunnelFront front, int station, int reach, Set<Position> cells) {
    Set<Position> jambs = jambs();
    long bottom = frame.world(floor(station));
    long top = frame.world(crown(station));
    cells.removeIf(at -> {
      var column = new Position(at.x(), 0, at.z());
      return !front.ahead(column)
          && (at.y() < bottom
              || at.y() > top
              || jambs.contains(column)
              || !front.shape().within(column, frame.left, frame.right));
    });
    outOf(front, station, reach, cells);
  }

  /// The cells straight out of the opening of a front, as far as its way goes and the site does.
  private void outOf(TunnelFront front, int station, int reach, Set<Position> cells) {
    Position step = front.shape().out();
    front
        .face()
        .forEach((column, over) -> {
          for (long out = 1; over && out <= reach; out++) {
            for (long up = floor(station); up <= crown(station); up++) {
              var at =
                  new Position(
                      column.x() + out * step.x(), frame.world(up), column.z() + out * step.z());
              if (room.site().isEmpty() || HostLine.contains(room.site().get(), at)) {
                cells.add(at);
              }
            }
          }
        });
  }

  /// The columns of the fronts beside their openings.
  private Set<Position> jambs() {
    var jambs = new HashSet<Position>();
    built.forEach(portal ->
        portal
            .front()
            .ifPresent(front ->
                front
                    .face()
                    .forEach((column, over) -> {
                      if (!over) {
                        jambs.add(column);
                      }
                    })));
    return jambs;
  }

  /// A headwall or a collar across the mouth. The sweep holds whole stretches. Where the face cuts
  /// a stretch short, the remaining columns are set separately after the sweep.
  private void portal(int station, int sign, Around outer, Around portal, Part part) {
    long line = frame.line(station);
    long top = line + portal.top();
    var columns =
        TunnelFace.columns(
            frame.walk, station, sign, frame.left, frame.right, portal.left(), portal.right());
    var swept = new HashSet<Position>();
    for (long across = portal.left(); across <= portal.right(); across++) {
      var stretch = frame.walk.stretch(across, station);
      if (stretch.stream().anyMatch(at -> !columns.containsKey(column(at)))) {
        continue;
      }
      long bottom = line + outer.bottom();
      if (tunnel.portalForm() == TypeSpec.Portal.HEADWALL) {
        bottom = founded(across, station, bottom, "the headwall");
      }
      face(across, station, bottom, top, part);
      stretch.forEach(at -> swept.add(column(at)));
      boolean over = across >= frame.left && across <= frame.right;
      if (over) {
        rim.addAll(frame.blocks(across, station, line));
      }
      long from = over ? crown(station) + 1 : line;
      for (long up = from; up <= top; up++) {
        rim.addAll(frame.blocks(across, station, up));
      }
    }

    columns.forEach((column, over) -> {
      if (swept.contains(column)) {
        return;
      }
      gaps.add(new Gap(column, station, over, top, part));
      long from = over ? crown(station) + 1 : line;
      for (long up = from; up <= top; up++) {
        rim.add(new Position(column.x(), frame.world(up), column.z()));
      }
    });
    if (frame.request.deck() instanceof TypeDeck.Bare) {
      Position step = Walk.step(frame.walk.facing(station));
      var out = new Position(sign * step.x(), 0, sign * step.z());
      sill(station, out, columns, part, _ -> true);
    }
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  /// Only the front block in each row of the opening takes the portal's material.
  ///
  /// @param out a step along x or z from the face into the open
  /// @param lined whether the courses of the lining may run on behind a column
  private void sill(
      int station,
      Position out,
      Map<Position, Boolean> columns,
      Part part,
      Predicate<Position> lined) {
    courses.put(
        station,
        frame.columns.at(0, station).stream()
            .filter(span -> span.rank() <= PartClasses.LINING && span.rank() > PartClasses.PORTAL)
            .toList());
    var inward = new Position(-out.x(), 0, -out.z());
    columns.forEach((column, over) -> {
      var ahead = new Position(column.x() + out.x(), 0, column.z() + out.z());
      if (!columns.containsKey(ahead)) {
        sills.add(new Sill(column, station, over, part, inward, lined.test(column)));
      }
    });
  }

  /// A neighboring station can bring the clear space through a wing or change the floor height at a
  /// step. Use the block immediately below the opening that is actually there.
  private void finishSills(Set<Position> clear) {
    for (Sill sill : sills) {
      Position column = sill.column();
      long y = frame.world(frame.line(sill.station()));
      var at = new Position(column.x(), y, column.z());
      var above = new Position(column.x(), y + 1, column.z());
      if (!sill.over() && !clear.contains(above) && !frame.reserved.contains(above)) {
        // Only the jamb beside the opening can show lining at its foot.
        Position step = sill.inward();
        var left = new Position(above.x() + step.z(), above.y(), above.z() - step.x());
        var right = new Position(above.x() - step.z(), above.y(), above.z() + step.x());
        if (!clear.contains(at)
            && !frame.reserved.contains(at)
            && (clear.contains(left) || clear.contains(right))) {
          jambs.put(at, sill.part());
        }
        continue;
      }
      while (clear.contains(at) || frame.reserved.contains(at)) {
        at = new Position(at.x(), at.y() - 1, at.z());
      }
      rim.add(at);
      frame.loose.put(at, new Spare.Held(PartClasses.RIB + 1, 0, sill.part()));
    }
  }

  /// The cells between offsets are single blocks, since no section of the sweep reaches them.
  void closeFace(Closing closing) {
    closing.finishJambs(jambs);
    if (!gaps.isEmpty()) {
      closeGaps(closing);
    }
    // On an axis each station has its own row. A break in a course can be a change of grade.
    if (sills.isEmpty() || straight()) {
      return;
    }
    for (Sill sill : sills) {
      closeBehind(sill, closing);
    }
  }

  /// The columns that have no complete stretch of their own.
  private void closeGaps(Closing closing) {
    var openings = new HashSet<Position>();
    mouths().forEach(mouth -> openings.addAll(mouth.mouth()));
    var taken = new HashSet<Position>();
    for (Position at : frame.reserved) {
      taken.add(new Position(at.x(), 0, at.z()));
    }
    for (Position at : openings) {
      taken.add(new Position(at.x(), 0, at.z()));
    }
    for (Gap gap : gaps) {
      if (gap.over()) {
        fillCourses(gap, closing);
      }
      long bottom = gap.over() ? crown(gap.station()) + 1 : frame.line(gap.station());
      if (!gap.over()
          && !taken.contains(gap.column())
          && tunnel.portalForm() == TypeSpec.Portal.HEADWALL) {
        bottom = founded(gap.column(), gap.station(), bottom, "the headwall");
      }
      for (long up = bottom; up <= gap.top(); up++) {
        var at = new Position(gap.column().x(), frame.world(up), gap.column().z());
        if (!openings.contains(at)) {
          closing.fillGap(at, gap.part());
        }
      }
    }
  }

  /// Copy the courses of the lining at this station, including each layer's own material.
  private void fillCourses(Gap gap, Closing closing) {
    for (Columns.Span span : courses.getOrDefault(gap.station(), List.of())) {
      for (long up = span.bottom(); up <= span.top(); up++) {
        var at = new Position(gap.column().x(), frame.world(up), gap.column().z());
        closing.fillGap(at, span.part());
      }
    }
  }

  /// A walked offset can miss a column even behind the last block of the face. Follow the actual
  /// courses inward and close only intervals bounded by blocks of the tunnel.
  private void closeBehind(Sill sill, Closing closing) {
    Position column = sill.column();
    Position step = sill.inward();
    long floor = frame.world(frame.line(sill.station()));
    if (!sill.lined() || !frame.loose.containsKey(new Position(column.x(), floor, column.z()))) {
      return;
    }
    int reach = Closing.reach(frame.right - frame.left + 1);
    for (Columns.Span span : requireNonNull(courses.get(sill.station()))) {
      for (long up = span.bottom(); up <= span.top(); up++) {
        long y = frame.world(up);
        var at = new Position(column.x(), y, column.z());
        if (!closing.unlined(at)) {
          continue;
        }
        var missing = new ArrayList<Position>();
        for (int i = 1; i <= reach; i++) {
          at = new Position(at.x() + step.x(), y, at.z() + step.z());
          if (frame.reserved.contains(at)) {
            break;
          }
          if (closing.unlined(at)) {
            missing.forEach(block -> closing.fillGap(block, span.part()));
            missing.clear();
            continue;
          }
          missing.add(at);
        }
      }
    }
  }

  /// Draws each portal from a section of the kit, over the first and the last `portal_long`
  /// stations. A mouth is drawn as the section has it, with no mirroring, since a section of a kit
  /// is one grid across the line.
  private void drawnPortals(Name name, Around outer) {
    long thick = tunnel.portalLong();
    if (thick > frame.length + 1) {
      throw frame.stop(
          "portal_long",
          -1,
          "portal_long",
          "a portal is longer than the tunnel, " + thick + " stations");
    }
    for (int station = frame.first; station <= frame.last(); station++) {
      boolean near = ends.near() && station - frame.first < thick;
      boolean far = ends.far() && frame.last() - station < thick;
      if (near || far) {
        drawnPortal(name, station);
      }
    }
    if (ends.near()) {
      built.add(drawn(name, frame.first, -1, outer));
    }
    if (ends.far()) {
      built.add(drawn(name, frame.last(), 1, outer));
    }
  }

  /// How far a drawn portal reaches at its end station.
  private Built drawn(Name name, int station, int sign, Around outer) {
    long left = outer.left();
    long right = outer.right();
    long top = outer.top();
    for (Section cell :
        frame.drawn(name, station, PartClasses.PORTAL, "portal_section", -1, "portal_section")) {
      left = Math.min(left, cell.across());
      right = Math.max(right, cell.across());
      top = Math.max(top, cell.toUp());
    }
    return new Built(
        station, sign, outer, new Around(left, right, outer.bottom(), top), top, Optional.empty());
  }

  /// The drawn portal at one station. Its feet are founded before it is drawn, so that they take
  /// the place of any air of the section under them.
  private void drawnPortal(Name name, int station) {
    List<Section> grid =
        frame.drawn(name, station, PartClasses.PORTAL, "portal_section", -1, "portal_section");
    long row = Long.MAX_VALUE;
    for (Section cell : grid) {
      if (overClear(cell)) {
        throw taken(name, "portal_section");
      }
      if (!Closing.air(cell.part())) {
        row = Math.min(row, cell.up());
      }
    }

    for (var foot : feet(grid, station, row).entrySet()) {
      long across = foot.getKey();
      long under = row;
      while (airAt(grid, across, under - 1)) {
        under--;
      }
      long from = frame.line(station) + row;
      long bottom =
          Math.min(founded(across, station, from, "the portal"), frame.line(station) + under);
      face(across, station, bottom, from - 1, foot.getValue());
    }
    for (Section cell : grid) {
      column(station, cell.across(), cell.up(), cell.toUp(), cell.part(), PartClasses.PORTAL);
    }
  }

  /// The columns of a drawn portal to found, with the part of each: those of its lowest filled row
  /// that stand outside the lining. When that row is over the clear space, a run of columns side by
  /// side of which one stands on the lining or is level with it, has none: the lining carries the
  /// run.
  private SortedMap<Long, Part> feet(List<Section> grid, int station, long row) {
    var filled = new TreeMap<Long, Part>();
    for (Section cell : grid) {
      if (cell.up() == row && !Closing.air(cell.part())) {
        filled.put(cell.across(), cell.part());
      }
    }
    long at = frame.line(station) + row;
    var feet = new TreeMap<Long, Part>();
    var run = new TreeMap<Long, Part>();
    boolean carried = false;
    for (var column : filled.entrySet()) {
      long across = column.getKey();
      if (!run.isEmpty() && across != run.lastKey() + 1) {
        if (!carried) {
          feet.putAll(run);
        }
        run.clear();
        carried = false;
      }
      run.put(across, column.getValue());
      carried |= row > height && (lined(across, station, at) || lined(across, station, at - 1));
    }
    if (!carried) {
      feet.putAll(run);
    }
    feet.keySet().removeIf(across -> lined(across, station, at));
    return feet;
  }

  /// Whether a section draws air in a column at a height from its `at` cell.
  private static boolean airAt(List<Section> grid, long across, long up) {
    return grid.stream()
        .anyMatch(cell ->
            cell.across() == across
                && cell.up() <= up
                && up <= cell.toUp()
                && Closing.air(cell.part()));
  }

  /// Whether the lining holds the block of a column at a height.
  private boolean lined(long across, int station, long height) {
    int rank = frame.columns.rank(across, station, height);
    return rank > PartClasses.PORTAL && rank <= PartClasses.LINING;
  }

  /// The lowest height of a column that goes down to bearing, as a wall's does: `bottom`, or the
  /// block above the lowest bearing under it in the column's stretch when that is further down.
  private long founded(long across, int station, long bottom, String what) {
    long lowest = bottom;
    for (Position at : frame.walk.stretch(across, station)) {
      lowest = Math.min(lowest, founded(at, station, bottom, what));
    }
    return lowest;
  }

  /// The bearing under a single column, including one which lies between walked offsets.
  private long founded(Position at, int station, long bottom, String what) {
    OptionalLong found = bearing(at, bottom);
    if (found.isEmpty()) {
      throw frame.ground(what, station);
    }
    return Math.min(bottom, found.getAsLong() - frame.base + 1);
  }

  /// The bearing under a column, below a height.
  private OptionalLong bearing(Position at, long below) {
    return frame
        .request
        .ground()
        .bearing(at.x(), at.z(), Supports.Bearing.ROCK, frame.world(below) - 1);
  }

  /// Gives a portal the cells of a column between two heights that are not of the clear space.
  private void face(long across, int station, long bottom, long top, Part part) {
    for (long at = bottom; at <= top; at++) {
      if (!clear(across, station, at)) {
        int cell = Math.toIntExact(at);
        frame.columns.claim(across, station, cell, cell, part, PartClasses.PORTAL, null);
      }
    }
  }

  /// Whether a run of a drawn section reaches into the clear space of its station.
  private boolean overClear(Section cell) {
    return cell.across() >= frame.left
        && cell.across() <= frame.right
        && cell.toUp() >= 1
        && cell.up() <= height;
  }

  /// The stop for a section of the kit that fills a cell of the clear space.
  private Refusal taken(Name name, String member) {
    return frame.stop(
        member,
        -1,
        member,
        "section " + name.text() + " of the kit does not leave the clear space empty");
  }
}
