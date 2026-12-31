package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;

/// The ground that a tunnel asks of an earthwork at its portals. The approach, outside a portal, is
/// cut or filled to the level of the tunnel's floor, as wide as the portal, with a face toward the
/// tunnel. The ground over the portal and behind it is held as it is, and so is the ground over
/// every column where the tunnel stands above its floor, so that the slopes of that cut do not take
/// the cover off the tunnel.
///
/// The floor level is that of the block under the clear space. Under a carried road it is the block
/// directly under the deck, which the road asks for too.
final class TunnelApproach {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x).thenComparingLong(Position::z);

  private static final List<Position> NEIGHBORS =
      List.of(
          new Position(-1, 0, 0),
          new Position(1, 0, 0),
          new Position(0, 0, -1),
          new Position(0, 0, 1));

  private static final Formation.Side[] SIDES = {
    Formation.Side.WEST, Formation.Side.EAST, Formation.Side.NORTH, Formation.Side.SOUTH
  };

  /// How many stations past a portal have the floor asked for, where the line goes on or not.
  private static final int PAST = 2;

  /// How many columns straight out of a slanted front are cleared over its whole width. The line
  /// leaves the front at an angle, so at one side the portal's width does not take them all in.
  private static final int VIEW = 6;

  /// How many stations from a portal show which way its line runs there.
  private static final int NEAR = 8;

  /// One column that is asked for: the height of its ground, the sides it is cut off on, and
  /// whether its ground is kept as it stands rather than brought to the floor's level.
  private record Pin(long top, EnumSet<Formation.Side> faces, boolean kept) {}

  /// What is looked at to find the columns.
  ///
  /// @param written the line with the stretch that the design gives
  /// @param built the same line with the stretch that is built
  /// @param own the columns of the tunnel, portals included, at height 0
  /// @param blocks the highest block of the tunnel in each column that it stands one in
  /// @param covered the columns that a covered stretch asks for
  /// @param planned the surface blocks of each roadway that the tunnel passes under
  /// @param cover which stations are covered
  /// @param ground the ground as it was before the tunnel
  /// @param carried whether a road is carried, whose deck is at the height of the line
  /// @param deck the height of the road's deck in each column, by the column at height 0
  /// @param bored whether each mouth stands where the cover allows, and so is cleared straight out
  record Site(
      StructureLine written,
      StructureLine built,
      Set<Position> own,
      Map<Position, Long> blocks,
      Set<Position> covered,
      Set<Position> planned,
      TunnelCover cover,
      Ground ground,
      boolean carried,
      Map<Position, Long> deck,
      long minCover,
      TunnelNeighbors neighbors,
      boolean bored) {
    /// The height of the highest natural rock or soil of a column.
    long surface(Position column) {
      return ground.surface(column.x(), column.z());
    }

    /// The height of the floor in a column of a station.
    long floor(Position column, long line) {
      return carried ? deck.getOrDefault(column, line) - 1 : line;
    }
  }

  private final Map<Position, Pin> pins = new TreeMap<>(ORDER);

  /// The ground before a front that a portal would hold, up to the height that it has.
  private final Map<Position, Long> opened = new TreeMap<>(ORDER);

  private TunnelApproach() {}

  /// What the portals of a tunnel ask.
  static TunnelApproach of(Site site, List<TunnelMouth> mouths) {
    var approach = new TunnelApproach();
    mouths.forEach(mouth -> approach.hold(site, mouth));
    var before = mouths.stream().map(mouth -> before(site, mouth)).toList();
    before.forEach(approach::open);
    var held = new TreeSet<Position>(ORDER);
    held.addAll(approach.pins.keySet());
    for (int i = 0; i < mouths.size(); i++) {
      approach.cut(site, mouths.get(i), before.get(i), held);
    }
    return approach;
  }

  /// The columns before the front of a slanted mouth. A front leaves the plane square to the line,
  /// so on one side it stands further into the tunnel than the station of its mouth, and what is
  /// between the two is approach all the same. Before a bored tunnel that is every column straight
  /// out of the front, also where the lining of a station from the mouth inward would reach it: the
  /// mouth is judged without these columns. Another tunnel leaves what that lining could reach.
  private static Set<Position> before(Site site, TunnelMouth mouth) {
    var before = new TreeSet<Position>(ORDER);
    var front = mouth.slant().flatMap(TunnelMouth.Slant::front);
    if (front.isEmpty()) {
      return before;
    }
    TunnelPortalShape shape = front.get().shape();
    Position out = shape.out();
    var lined = new TreeMap<Position, Long>(ORDER);
    if (!site.bored()) {
      int far = mouth.sign() < 0 ? site.written().stations().size() - 1 : 0;
      add(lined, site.written(), half(mouth.left(), mouth.right()), mouth.station(), far);
    }
    long view = site.bored() ? VIEW : 0;
    long most = 2 * half(mouth.portalLeft(), mouth.portalRight()) + 2;
    for (Position face : front.get().face().keySet()) {
      for (long step = 1; step <= most; step++) {
        var at = new Position(face.x() + step * out.x(), 0, face.z() + step * out.z());
        if (front.get().ahead(at)
            && (step <= view || shape.within(at, mouth.portalLeft(), mouth.portalRight()))
            && !lined.containsKey(at)) {
          before.add(at);
        }
      }
    }
    return before;
  }

  /// Lets go of the ground that is held before a front, which would stand in front of it. The
  /// tunnel still takes from it what is in its way in.
  private void open(Set<Position> before) {
    for (Position column : before) {
      Pin pin = pins.get(column);
      if (pin != null) {
        pins.remove(column);
        opened.put(column, pin.top());
      }
    }
  }

  /// Holds the ground over the portal as it is, and over the tunnel behind it as far as the slopes
  /// of the cut could take its cover.
  private void hold(Site site, TunnelMouth mouth) {
    StructureLine built = site.built();
    int reach = Math.toIntExact(3 * (mouth.roof() + site.minCover()));
    int inward = Math.clamp(mouth.station() - mouth.sign() * reach, built.first(), built.last());
    var columns = new TreeMap<Position, Long>(ORDER);
    add(
        columns,
        built,
        half(mouth.portalLeft(), mouth.portalRight()),
        mouth.station(),
        mouth.station());
    // Behind a bored portal the hill is kept across the whole portal, so that no slot opens beside
    // it. A covered portal gets its hill from the earthwork, which fills beside the box.
    boolean fills = site.cover().covered(mouth.station() - site.built().first());
    add(
        columns,
        built,
        fills ? half(mouth.left(), mouth.right()) : half(mouth.portalLeft(), mouth.portalRight()),
        inward,
        mouth.station());
    if (!fills) {
      close(columns, site, mouth, inward(built, mouth));
    }
    // A slanted front reaches columns that no station's width takes in. Left out, an earthwork
    // would slope them, and then could not give the ground back while the tunnel stands there.
    var front = mouth.slant().flatMap(TunnelMouth.Slant::front);
    if (site.bored() && front.isPresent()) {
      long line = built.stations().get(mouth.station()).y();
      front.get().face().keySet().forEach(at -> columns.putIfAbsent(at, line));
      front.get().behind().keySet().forEach(at -> columns.putIfAbsent(at, line));
    }
    columns.forEach((column, line) -> {
      long surface = site.surface(column);
      boolean under =
          site.covered().contains(column)
              || site.planned().stream()
                  .anyMatch(at -> at.x() == column.x() && at.z() == column.z());
      if (!under && surface >= site.floor(column, line)) {
        pins.put(column, new Pin(surface, allFaces(), true));
      }
    });
  }

  /// Adds the columns between the tunnel and the hill held behind a portal. Where the line runs on
  /// a slant the portal stands on a stair, and the first held column behind one of its blocks can
  /// be some blocks further in, with columns between whose nearest station is outside the portal.
  /// Left out, they would be cut to a strip open to the sky.
  private static void close(
      Map<Position, Long> columns, Site site, TunnelMouth mouth, Position step) {
    long wide = half(mouth.portalLeft(), mouth.portalRight());
    var standing = new TreeSet<Position>(ORDER);
    standing.addAll(site.blocks().keySet());
    for (Position column : standing) {
      var strip = new ArrayList<Position>();
      Position at = new Position(column.x() + step.x(), 0, column.z() + step.z());
      while (!columns.containsKey(at) && strip.size() < wide) {
        strip.add(at);
        at = new Position(at.x() + step.x(), 0, at.z() + step.z());
      }
      Long height = columns.get(at);
      if (height != null) {
        strip.forEach(behind -> columns.put(behind, height));
      }
    }
  }

  /// One block from a portal into the tunnel, along x or z, whichever the line runs more along.
  private static Position inward(StructureLine line, TunnelMouth mouth) {
    List<Position> stations = line.stations();
    Position here = stations.get(mouth.station());
    Position there =
        stations.get(Math.clamp(mouth.station() - mouth.sign() * NEAR, 0, stations.size() - 1));
    long x = there.x() - here.x();
    long z = there.z() - here.z();
    return Math.abs(x) >= Math.abs(z)
        ? new Position(Long.signum(x), 0, 0)
        : new Position(0, 0, Long.signum(z));
  }

  /// Asks for the floor level outside a portal: over the stations that were left out, and a little
  /// way past the portal where nothing was.
  private void cut(Site site, TunnelMouth mouth, Set<Position> before, Set<Position> held) {
    StructureLine written = site.written();
    int station = mouth.station();
    int stations = written.stations().size();
    // The far end of the stations left out, or a little way past the portal.
    int left = mouth.sign() < 0 ? written.first() : written.last();
    int past = station + mouth.sign() * PAST;
    int end = mouth.sign() < 0 ? Math.min(left, past) : Math.max(left, past);
    end = Math.clamp(end, 0, stations - 1);
    int from = station + mouth.sign();
    // The next tunnel of the road keeps its own floor and the ground over it.
    boolean meets = false;
    for (int next = from; (end - next) * mouth.sign() >= 0; next += mouth.sign()) {
      if (site.neighbors().cover(next)) {
        end = next - mouth.sign();
        meets = true;
        break;
      }
    }
    long wide = half(mouth.portalLeft(), mouth.portalRight());

    var columns = new TreeMap<Position, Long>(ORDER);
    if ((end - from) * mouth.sign() >= 0) {
      add(columns, written, wide, from, end);
    }
    int beyond = PAST - Math.abs(end - station);
    if (beyond > 0 && !meets) {
      extend(columns, written, wide, end, mouth.sign(), beyond);
    }
    before.forEach(column -> columns.putIfAbsent(column, written.stations().get(station).y()));
    boolean fills = site.cover().covered(station - site.built().first());
    columns.forEach((column, line) -> {
      // A column before the portal that the tunnel writes in, as at the stair of a slanted mouth,
      // is part of the approach: left out, an earthwork would slope it as it liked.
      if (held.contains(column) || site.covered().contains(column)) {
        return;
      }
      long floor = site.floor(column, line);
      // Where the tunnel stands above the floor, as its wall or roof does at the stair of a
      // slanted mouth, the ground is its cover and is kept.
      if (site.blocks().getOrDefault(column, floor) > floor) {
        if (site.surface(column) >= floor) {
          pins.put(column, new Pin(site.surface(column), allFaces(), true));
        }
        return;
      }
      // Every column is pinned, whatever stands in it now. Lower ground may be the cutting of the
      // last build under a line that has since been raised, which an earthwork gives back, or it
      // would let a fill into the mouth. A covered portal is filled behind, and its pins keep that
      // fill out: they are cut off on every side, so that the fill may end in a step beside them.
      pins.put(column, new Pin(floor, fills ? allFaces() : faces(site, held, column), false));
    });
  }

  private static EnumSet<Formation.Side> allFaces() {
    return EnumSet.allOf(Formation.Side.class);
  }

  /// The sides of a column that the tunnel or ground that is held for it is on.
  private static EnumSet<Formation.Side> faces(Site site, Set<Position> held, Position column) {
    var faces = EnumSet.noneOf(Formation.Side.class);
    for (int side = 0; side < SIDES.length; side++) {
      Position step = NEIGHBORS.get(side);
      var next = new Position(column.x() + step.x(), 0, column.z() + step.z());
      if (site.own().contains(next) || held.contains(next)) {
        faces.add(SIDES[side]);
      }
    }
    return faces;
  }

  /// How far to each side of the line two offsets reach.
  private static long half(long left, long right) {
    return Math.max(-left, right);
  }

  /// Adds the columns within `wide` of the line whose nearest station is between two, each with
  /// that station's height.
  private static void add(
      Map<Position, Long> columns, StructureLine line, long wide, int one, int other) {
    // A tight bend may not hold the band, which is as wide on each side as the portal's wider one.
    var level = line.corners().stream().map(at -> new Position(at.x(), 0, at.z())).toList();
    var path = new Path(level, line.radii(), Path.Laying.WALKED);
    if (!path.fitsAt(-wide) || !path.fitsAt(wide)) {
      throw Walk.unlayable(path.fitsAt(-wide) ? wide : -wide, line.corners());
    }
    List<Path.BandCell> band = line.line().cells(2 * wide + 1);
    int first = Math.min(one, other);
    int last = Math.max(one, other);
    for (Position at : CarriedDeck.surface(line.stations(), band, first, last)) {
      columns.put(new Position(at.x(), 0, at.z()), at.y());
    }
  }

  /// Adds the columns past the last station of the line, the way the line leaves it.
  private static void extend(
      Map<Position, Long> columns,
      StructureLine line,
      long wide,
      int station,
      int sign,
      int blocks) {
    Position end = line.stations().get(station);
    Position out = TunnelPortals.out(line, station, sign);
    long length = out.x() * out.x() + out.z() * out.z();
    long reach = 2 * (wide + blocks);
    var found = new TreeMap<Position, Long>(ORDER);
    for (long dx = -reach; dx <= reach; dx++) {
      for (long dz = -reach; dz <= reach; dz++) {
        long along = dx * out.x() + dz * out.z();
        long across = dz * out.x() - dx * out.z();
        if (along > 0
            && along * along <= blocks * blocks * length
            && across * across * 4 <= (2 * wide + 1) * (2 * wide + 1) * length) {
          found.put(new Position(end.x() + dx, 0, end.z() + dz), end.y());
        }
      }
    }
    found.forEach(columns::putIfAbsent);
  }

  /// The height up to which the ground of a column is asked to stay as it stands, which is below
  /// all ground where the floor level is asked for. Empty where nothing is asked.
  OptionalLong kept(Position column) {
    Long before = opened.get(column);
    if (before != null) {
      return OptionalLong.of(before);
    }
    Pin pin = pins.get(column);
    if (pin == null) {
      return OptionalLong.empty();
    }
    return OptionalLong.of(pin.kept() ? pin.top() : Long.MIN_VALUE);
  }

  /// A collar can clear the surveyed surface of a pinned column. Earthworks permits a kept passage
  /// directly below that surface, but the surface itself must stay outside the keep.
  boolean pinsSurface(Position at) {
    Pin pin = pins.get(new Position(at.x(), 0, at.z()));
    return pin != null && pin.kept() && pin.top() == at.y();
  }

  /// Asks the earthwork for each column.
  void claim(StructureFormation formation) {
    pins.forEach((column, pin) -> {
      int x = Math.toIntExact(column.x());
      int z = Math.toIntExact(column.z());
      int top = Math.toIntExact(pin.top());
      if (pin.faces().isEmpty()) {
        formation.column(x, z, top, 0);
      }
      for (Formation.Side side : pin.faces()) {
        formation.face(x, z, top, side);
      }
    });
  }
}
