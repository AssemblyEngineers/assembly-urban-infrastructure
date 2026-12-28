package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.air;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// The rows of a tunnel, beside those of each structure: the lining closes the clear space, the
/// clear space is empty, the ground over it is thick enough, what a covered stretch asks of an
/// earthwork is what it can keep, no water or lava gets in and no block is left to fall.
final class TunnelRows {

  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static final BlockState WATER = new BlockState("minecraft:water", Map.of());

  private static final String LAVA = "minecraft:lava";

  /// The row of the protection, which runs only where the solve proposes one.
  static final String GUARD_ROW = "guard_holds_lining";

  static final List<CheckRow> ROWS =
      List.of(
          new CheckRow(
              "clear_space",
              "The clear space is empty up to the height of the type, apart from the carried road.",
              TunnelRows::filled),
          new CheckRow(
              "lining_continuous",
              "The lining closes every face of the clear space but the two mouths.",
              TunnelRows::open),
          new CheckRow(
              "road_gets_out",
              "Past each end nothing of the tunnel stands over the carried road, as high as the clear"
                  + " space.",
              TunnelRows::across),
          new CheckRow(
              "cover",
              "Over the lining lie as many solid blocks as min_cover asks, where a covered column has"
                  + " them once the ground is at the height it asks for.",
              TunnelRows::thin),
          new CheckRow(
              "opening_kept",
              "Each column that asks for ground, of a covered station or of a bore under a road,"
                  + " opens its clear space under a roof of two or more. In the tunnel's own plan"
                  + " the clear space of these and of every covered column holds only its cells and"
                  + " air; what an earthwork plans there is not seen.",
              TunnelRows::unopened),
          new CheckRow(
              "liquid_kept_out",
              "No water or lava stands in the clear space or would run into it.",
              TunnelRows::wet),
          new CheckRow(
              "falling_blocks_stay",
              "No block that falls is left with nothing under it.",
              TunnelRows::fallen),
          new CheckRow(
              "portal_walls",
              "A headwall and a collar cover the mouth as their type says, portal_out past the lining"
                  + " and portal_up over it. A headwall also has three courses or more and stands on"
                  + " rock, as a wall does.",
              TunnelRows::headwalls),
          new CheckRow(
              "portal_rim",
              "The face of a headwall or collar has no rib or light in it.",
              TunnelRows::rim),
          new CheckRow(
              "mouth_open",
              "Each portal leaves the mouth as wide and as high as the clear space.",
              TunnelRows::narrowed),
          new CheckRow(
              GUARD_ROW,
              "The protection that the solve proposes holds every block of the lining.",
              TunnelRows::unguarded));

  private TunnelRows() {}

  private static CheckBore bore(CheckCells cells) {
    return cells.request().bore().orElseThrow();
  }

  /// The blocks of the lining that are outside the protection.
  private static List<Position> unguarded(CheckCells cells) {
    Box box = bore(cells).guard().orElseThrow();
    return cells.set().keySet().stream()
        .filter(cells::lining)
        .filter(at -> !holds(box, at))
        .toList();
  }

  private static boolean holds(Box box, Position at) {
    return at.x() >= box.min().x()
        && at.x() <= box.max().x()
        && at.y() >= box.min().y()
        && at.y() <= box.max().y()
        && at.z() >= box.min().z()
        && at.z() <= box.max().z();
  }

  /// The cells that have to be clear and are not.
  private static List<Position> filled(CheckCells cells) {
    var filled = new ArrayList<Position>();
    for (CheckBore.Column column : bore(cells).columns()) {
      long bottom = bottom(cells, column);
      for (long y = bottom; y < bottom + bore(cells).height(); y++) {
        Position at = at(column, y);
        if (!standsOpen(cells, at) && !cells.request().flooded().contains(at)) {
          filled.add(at);
        }
      }
    }
    return filled;
  }

  /// Where a column's clear space starts. Where the line steps near the column, it may start at any
  /// of the heights the line has there, where it is clear from there.
  private static long bottom(CheckCells cells, CheckBore.Column column) {
    long floor = column.floor().y();
    if (clearFrom(cells, column, floor)) {
      return floor;
    }
    for (long bottom = column.lowest(); bottom <= column.highest(); bottom++) {
      if (clearFrom(cells, column, bottom)) {
        return bottom;
      }
    }
    return floor;
  }

  private static boolean clearFrom(CheckCells cells, CheckBore.Column column, long bottom) {
    for (long y = bottom; y < bottom + bore(cells).height(); y++) {
      if (!standsOpen(cells, at(column, y))) {
        return false;
      }
    }
    return true;
  }

  /// Whether a cell of the clear space is as it should be: empty, or a block of the carried deck,
  /// which on a climb reaches a block up into the clear space at its edges.
  private static boolean standsOpen(CheckCells cells, Position at) {
    return empty(cells, at) || cells.request().carried().contains(at);
  }

  private static Position at(CheckBore.Column column, long y) {
    return new Position(column.floor().x(), y, column.floor().z());
  }

  private static Set<Position> clear(CheckCells cells) {
    var clear = new HashSet<Position>();
    for (CheckBore.Column column : bore(cells).columns()) {
      long bottom = bottom(cells, column);
      for (long y = bottom; y < bottom + bore(cells).height(); y++) {
        Position at = at(column, y);
        if (!cells.request().carried().contains(at)) {
          clear.add(at);
        }
      }
      // Where the line steps, a column may be clear over more than one height of its own.
      for (long y = column.lowest(); y < column.highest() + bore(cells).height(); y++) {
        if (cells.removed().contains(at(column, y))) {
          clear.add(at(column, y));
        }
      }
    }
    return clear;
  }

  /// The cells beside the clear space, other than out of a mouth, that hold no block of the tunnel
  /// and none of the carried deck and are not over the road past an end, and the floor of a pass of
  /// the line that another pass has run into.
  private static List<Position> open(CheckCells cells) {
    Set<Position> clear = clear(cells);
    Set<Position> road = pastTheEnds(cells);
    var open = new HashSet<Position>();
    for (Position at : clear) {
      for (Position next : CheckCells.faces(at)) {
        boolean closed =
            clear.contains(next)
                || cells.request().carried().contains(next)
                || road.contains(next)
                || cells.set().containsKey(next) && !air(cells.set().get(next).state())
                || mouth(cells, next);
        if (!closed) {
          open.add(next);
        }
      }
    }
    open.addAll(runTogether(cells));
    return List.copyOf(open);
  }

  /// Where two passes of the line over one column are at different levels with no block between
  /// them: the floor that the upper of the two lacks. Two passes at one level make one wider room.
  private static List<Position> runTogether(CheckCells cells) {
    var bottoms = new HashMap<Position, List<CheckBore.Column>>();
    for (CheckBore.Column column : bore(cells).columns()) {
      var at = new Position(column.floor().x(), 0, column.floor().z());
      bottoms.computeIfAbsent(at, _ -> new ArrayList<>()).add(column);
    }
    var lacking = new ArrayList<Position>();
    for (List<CheckBore.Column> passes : bottoms.values()) {
      for (CheckBore.Column upper : passes) {
        for (CheckBore.Column lower : passes) {
          long above = bottom(cells, upper) - bottom(cells, lower);
          if (upper.pass() != lower.pass() && above > 1 && above <= bore(cells).height()) {
            lacking.add(at(upper, bottom(cells, upper) - 1));
          }
        }
      }
    }
    return lacking;
  }

  /// Whether a cell beside the clear space lies out of an end of the line. On a slant the mouth is
  /// a stair of cells, so the step into such a cell may go sideways.
  private static boolean mouth(CheckCells cells, Position next) {
    long reach = bore(cells).reach();
    return bore(cells).mouths().stream()
        .anyMatch(mouth -> {
          long x = next.x() - mouth.end().x();
          long z = next.z() - mouth.end().z();
          return mouth.way().contains(next)
              || Math.max(Math.abs(x), Math.abs(z)) <= reach && x * mouth.dx() + z * mouth.dz() > 0;
        });
  }

  /// The blocks of the tunnel that stand over the carried road past an end of it.
  private static List<Position> across(CheckCells cells) {
    return pastTheEnds(cells).stream()
        .filter(at -> cells.set().containsKey(at) && !air(cells.set().get(at).state()))
        .filter(at -> !cells.request().flooded().contains(at))
        .toList();
  }

  /// The cells over the carried deck past each end, as high as the clear space: those over a block
  /// of the deck whose nearest station of the road lies past the end and within its reach along the
  /// road, apart from the columns of the clear space.
  private static Set<Position> pastTheEnds(CheckCells cells) {
    CheckBore.Road road = bore(cells).road();
    var tunnel = new HashSet<Position>();
    bore(cells)
        .columns()
        .forEach(column -> tunnel.add(new Position(column.floor().x(), 0, column.floor().z())));

    var past = new LinkedHashSet<Position>();
    for (Position deck : cells.request().carried()) {
      if (tunnel.contains(new Position(deck.x(), 0, deck.z())) || !nearAnEnd(road, deck)) {
        continue;
      }
      long station = nearest(road, deck);
      // A walk or a sign in the way in is the road's, but the height reserved over the road
      // past the mouth still starts at the deck.
      if (deck.y() > road.stations().get(Math.toIntExact(station)).y()) {
        continue;
      }
      long beyond = Math.max(road.first() - station, station - road.last());
      if (beyond > 0 && beyond <= road.reach()) {
        for (long y = 1; y <= bore(cells).height(); y++) {
          past.add(CheckCells.up(deck, y));
        }
      }
    }
    return past;
  }

  /// Whether a block of the deck is close enough to an end of the tunnel to have a station just
  /// past it as its nearest, which spares the search for that station everywhere else.
  private static boolean nearAnEnd(CheckBore.Road road, Position deck) {
    // A block of a deck lies within half its width of the line, and a reach is over that width.
    long near = 2 * road.reach();
    return Stream.of(road.first(), road.last())
        .filter(end -> end < road.stations().size())
        .map(end -> road.stations().get(Math.toIntExact(end)))
        .anyMatch(at -> Math.abs(deck.x() - at.x()) <= near && Math.abs(deck.z() - at.z()) <= near);
  }

  /// The station of the road nearest to a block in plan, the earlier one when two are as near.
  private static long nearest(CheckBore.Road road, Position block) {
    long nearest = 0;
    long least = Long.MAX_VALUE;
    for (int station = 0; station < road.stations().size(); station++) {
      long x = road.stations().get(station).x() - block.x();
      long z = road.stations().get(station).z() - block.z();
      if (x * x + z * z < least) {
        nearest = station;
        least = x * x + z * z;
      }
    }
    return nearest;
  }

  /// The cells that a portal has to fill and does not, and those of a headwall that the rows of a
  /// wall fail.
  private static List<Position> headwalls(CheckCells cells) {
    var failing = new LinkedHashSet<Position>();
    Set<Position> clear = clear(cells);
    Set<Position> road = pastTheEnds(cells);
    for (CheckBore.Portal portal : bore(cells).portals()) {
      portal.cover().stream()
          .filter(at -> !clear.contains(at) && !road.contains(at))
          .filter(at -> !cells.request().carried().contains(at))
          .filter(at -> !cells.set().containsKey(at) || air(cells.set().get(at).state()))
          .forEach(failing::add);
      CheckMembers.Wall wall = portal.wall().orElse(null);
      if (wall == null) {
        continue;
      }
      var standing = new HashSet<Position>();
      wall.stations().forEach(station -> standing.addAll(station.columns()));
      var columns =
          WallRows.columns(
              cells,
              at ->
                  standing.contains(new Position(at.x(), 0, at.z()))
                      && !air(cells.set().get(at).state()));
      failing.addAll(WallRows.broken(wall, columns));
      failing.addAll(WallRows.shallow(wall, columns));
      failing.addAll(WallRows.unfounded(cells, wall, columns));
    }
    return List.copyOf(failing);
  }

  /// The parts of a rib or of a record of sections that reach the face. A built guide keeps its own
  /// place, as it does in the lining.
  private static List<Position> rim(CheckCells cells) {
    return bore(cells).portals().stream()
        .flatMap(portal -> Stream.concat(portal.cover().stream(), portal.threshold().stream()))
        .filter(cells::ribOrLight)
        .distinct()
        .toList();
  }

  /// The blocks of a portal that stand in the mouth.
  private static List<Position> narrowed(CheckCells cells) {
    return bore(cells).portals().stream()
        .flatMap(portal -> portal.mouth().stream())
        .filter(at -> cells.portal(at) && !air(cells.set().get(at).state()))
        .toList();
  }

  /// The cells on top of the tunnel in the columns where too little ground is over them. A portal
  /// is no part of what the ground covers.
  private static List<Position> thin(CheckCells cells) {
    var tops = new HashMap<Position, Long>();
    var touched = new HashSet<>(cells.set().keySet());
    touched.removeIf(cells::portal);
    touched.addAll(clear(cells));
    for (Position at : touched) {
      tops.merge(new Position(at.x(), 0, at.z()), at.y(), Math::max);
    }
    Map<Position, CheckBore.Covered> asks = asks(cells);
    var thin = new ArrayList<Position>();
    tops.keySet().removeAll(bore(cells).uncovered());
    tops.forEach((column, top) -> {
      CheckBore.Covered ask = asks.get(column);
      // What stands over a bored column is enough, over a dry cave too.
      boolean stands = (ask == null || ask.bored()) && covered(cells, column, top);
      if (!stands && (ask == null || !backfilled(cells, ask, top))) {
        thin.add(new Position(column.x(), top, column.z()));
      }
    });
    return thin;
  }

  /// The cells of a listed column that an earthwork could not keep as its opening: a clear cell
  /// outside the opening, an opening or a roof under two blocks high, and, of a column that asks
  /// for nothing too, anything that the tunnel's own plan leaves in the clear space that is no air
  /// and none of the tunnel's. A cell that the tunnel clears counts as air, whatever an earthwork
  /// plans into it.
  private static List<Position> unopened(CheckCells cells) {
    Map<Position, CheckBore.Covered> asks = asks(cells);
    var unopened = new TreeSet<Position>();
    for (Position at : clear(cells)) {
      CheckBore.Covered ask = asks.get(new Position(at.x(), 0, at.z()));
      if (ask != null && ask.asks() && (at.y() < ask.from() || at.y() > ask.to())) {
        unopened.add(at);
      }
    }
    for (CheckBore.Covered ask : asks.values()) {
      if (ask.from() > ask.to()) {
        continue;
      }
      if (ask.asks() && (ask.to() - ask.from() < 1 || ask.top() - ask.to() < 2)) {
        unopened.add(new Position(ask.at().x(), ask.from(), ask.at().z()));
      }
      for (long y = ask.from(); y <= ask.to(); y++) {
        var at = new Position(ask.at().x(), y, ask.at().z());
        boolean kept = cells.set().containsKey(at) || cells.request().flooded().contains(at);
        if (!kept && !empty(cells, at)) {
          unopened.add(at);
        }
      }
    }
    return List.copyOf(unopened);
  }

  private static Map<Position, CheckBore.Covered> asks(CheckCells cells) {
    var asks = new TreeMap<Position, CheckBore.Covered>();
    bore(cells).covered().forEach(column -> asks.put(column.at(), column));
    return asks;
  }

  /// The highest natural rock or soil over a column's highest cell and no higher than it asks for,
  /// which is what an earthwork leaves as it is.
  private static long ground(CheckCells cells, CheckBore.Covered ask, long top) {
    for (long y = ask.top(); y > top; y--) {
      var at = new Position(ask.at().x(), y, ask.at().z());
      Optional<BlockState> there = cells.block(at).filter(CheckBore::covers);
      if (there.filter(state -> natural(cells, state)).isPresent()) {
        return y;
      }
    }
    return top;
  }

  private static boolean natural(CheckCells cells, BlockState state) {
    return cells.request().world().natural().test(state.block());
  }

  /// Whether the ground over a covered column is as thick as is asked once an earthwork has run:
  /// that many solid blocks lie on each other directly over its highest cell. What the earthwork
  /// fills again counts as solid. Where the column asks for a height, so does what it fills from
  /// the ground up to there, and natural ground above that height does not count, since the
  /// earthwork cuts it. Nothing is passed over, since the ground over a gap would hang over the
  /// open cut. The surface of a crossed roadway is the last block that counts.
  private static boolean backfilled(CheckCells cells, CheckBore.Covered ask, long top) {
    long least = bore(cells).minCover();
    long ground = ground(cells, ask, top);
    long count = 0;
    for (long y = top + 1; count < least; y++) {
      var at = new Position(ask.at().x(), y, ask.at().z());
      if (bore(cells).planned().contains(at)) {
        return count + 1 >= least;
      }
      Optional<BlockState> there = cells.block(at);
      boolean raised = y <= ask.top() && y > ground;
      boolean filled = raised || ask.refilled().contains(y);
      boolean cut =
          ask.asks() && y > ask.top() && there.filter(state -> natural(cells, state)).isPresent();
      if (!filled && (cut || there.filter(CheckBore::covers).isEmpty())) {
        return false;
      }
      count++;
    }
    return true;
  }

  /// Whether the ground over a column's highest cell is as thick as is asked: somewhere over it,
  /// before the count ends, lie that many solid blocks on each other. Air and plants are passed
  /// over, and the count starts anew above them. The surface of a crossed roadway is the last block
  /// that counts. Water, lava, any other block that is not solid and a cell that the snapshot lacks
  /// end the count.
  private static boolean covered(CheckCells cells, Position column, long top) {
    long least = bore(cells).minCover();
    long count = 0;
    for (long y = top + 1; count < least; y++) {
      var at = new Position(column.x(), y, column.z());
      if (bore(cells).planned().contains(at)) {
        return count + 1 >= least;
      }
      Optional<BlockState> there = cells.block(at);
      if (there.filter(CheckBore::covers).isPresent()) {
        count++;
      } else if (there.filter(CheckBore::loose).isPresent()) {
        count = 0;
      } else {
        return false;
      }
    }
    return true;
  }

  /// The liquid that stands in the clear space, or beside or over a cell of it where it would get
  /// in.
  private static List<Position> wet(CheckCells cells) {
    Set<Position> clear = clear(cells);
    var wet = new HashSet<Position>();
    for (Position at : clear) {
      if (after(cells, at).filter(TunnelRows::liquid).isPresent()) {
        wet.add(at);
        continue;
      }
      for (Position next : CheckCells.faces(at)) {
        // Water does not run up.
        if (next.y() < at.y() || clear.contains(next)) {
          continue;
        }
        Optional<BlockState> there = after(cells, next);
        if (there.filter(TunnelRows::liquid).isPresent()) {
          wet.add(next);
        }
      }
    }
    return List.copyOf(wet);
  }

  private static boolean liquid(BlockState state) {
    return CheckCells.holdsWater(state) || state.block().equals(LAVA);
  }

  /// The blocks that fall and would have nothing under them: one that the plan takes outside the
  /// clear space, and one over a cell that the plan leaves empty.
  private static List<Position> fallen(CheckCells cells) {
    Set<Position> clear = clear(cells);
    var fallen = new HashSet<Position>();
    for (Position at : cells.removed()) {
      if (!clear.contains(at)
          && !cells.request().own().contains(at)
          && cells.block(at).filter(CheckBore::falls).isPresent()) {
        fallen.add(at);
      }
    }
    var emptied = new HashSet<>(cells.removed());
    emptied.addAll(clear);
    for (Position at : emptied) {
      var above = CheckCells.up(at, 1);
      if (!cells.set().containsKey(above)
          && !emptied.contains(above)
          && empty(cells, at)
          && cells.block(above).filter(CheckBore::falls).isPresent()) {
        fallen.add(above);
      }
    }
    return List.copyOf(fallen);
  }

  /// Whether a cell is empty once the plan is applied.
  private static boolean empty(CheckCells cells, Position at) {
    return after(cells, at).filter(CheckCells::air).isPresent();
  }

  private static Optional<BlockState> after(CheckCells cells, Position at) {
    var set = cells.set().get(at);
    if (set != null) {
      return Optional.of(set.state());
    }
    if (cells.removed().contains(at)) {
      return Optional.of(cells.request().flooded().contains(at) ? WATER : AIR);
    }
    return cells.block(at);
  }
}
