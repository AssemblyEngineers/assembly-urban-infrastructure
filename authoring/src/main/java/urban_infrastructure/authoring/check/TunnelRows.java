package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.air;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The rows of a tunnel, beside those of each structure: the lining closes the clear space, the
/// clear space is empty, the ground over it is thick enough, no water or lava gets in and no block
/// is left to fall.
final class TunnelRows {
  private static final Pattern FALLING =
      Pattern.compile(
          "minecraft:((red_|suspicious_)?sand|(suspicious_)?gravel|.*_concrete_powder"
              + "|(chipped_|damaged_)?anvil)");

  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static final BlockState WATER = new BlockState("minecraft:water", Map.of());

  private static final String LAVA = "minecraft:lava";

  static final List<CheckRow> ROWS =
      List.of(
          new CheckRow(
              "clear_space",
              "The clear space is empty and as high as the type says at every station.",
              TunnelRows::filled),
          new CheckRow(
              "lining_continuous",
              "The lining closes every face of the clear space but the two mouths.",
              TunnelRows::open),
          new CheckRow(
              "cover",
              "Over the lining lie as many solid blocks as min_cover asks.",
              TunnelRows::thin),
          new CheckRow(
              "liquid_kept_out",
              "No water or lava stands in the clear space or would run into it.",
              TunnelRows::wet),
          new CheckRow(
              "falling_blocks_stay",
              "No block that falls is left with nothing under it.",
              TunnelRows::fallen));

  private TunnelRows() {}

  private static CheckBore bore(CheckCells cells) {
    return cells.request().bore().orElseThrow();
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
        clear.add(at(column, y));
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
  /// and none of the carried deck, and the floor of a pass of the line that another pass has run
  /// into.
  private static List<Position> open(CheckCells cells) {
    Set<Position> clear = clear(cells);
    var open = new HashSet<Position>();
    for (Position at : clear) {
      for (Position next : CheckCells.faces(at)) {
        boolean closed =
            clear.contains(next)
                || cells.request().carried().contains(next)
                || cells.set().containsKey(next) && !air(cells.set().get(next).state())
                || mouth(cells, at, next);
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

  /// Whether a cell beside the clear space lies out of an end of the line: beyond the end, or one
  /// step outward from a clear cell of the last two blocks before it. On a slant the mouth is a
  /// stair of cells, some of which lie a little behind the end.
  private static boolean mouth(CheckCells cells, Position from, Position next) {
    long reach = bore(cells).reach();
    return bore(cells).mouths().stream()
        .anyMatch(mouth -> {
          long x = next.x() - mouth.end().x();
          long z = next.z() - mouth.end().z();
          long away = Math.max(Math.abs(x), Math.abs(z));
          if (away > reach) {
            return false;
          }
          long beyond = x * mouth.dx() + z * mouth.dz();
          long outward = (next.x() - from.x()) * mouth.dx() + (next.z() - from.z()) * mouth.dz();
          long length = mouth.dx() * mouth.dx() + mouth.dz() * mouth.dz();
          // A stair lies within half the width of the clear space, which is half the reach.
          return beyond > 0
              || outward > 0 && away <= reach / 2 + 2 && beyond * beyond <= 4 * length;
        });
  }

  /// The cells on top of the tunnel in the columns where too little ground is over them.
  private static List<Position> thin(CheckCells cells) {
    var tops = new HashMap<Position, Long>();
    var touched = new HashSet<>(cells.set().keySet());
    touched.addAll(clear(cells));
    for (Position at : touched) {
      tops.merge(new Position(at.x(), 0, at.z()), at.y(), Math::max);
    }
    var thin = new ArrayList<Position>();
    tops.forEach((column, top) -> {
      if (cover(cells, column, top) < bore(cells).minCover()) {
        thin.add(new Position(column.x(), top, column.z()));
      }
    });
    return thin;
  }

  /// The solid blocks directly over a column's highest cell, up to the least that is asked. Air,
  /// water, lava, leaves and plants end the count, as does a cell the snapshot lacks, and the
  /// surface of a crossed roadway is the last that counts. Where the tunnel is in a void, the air
  /// and plants over it are passed over first.
  private static long cover(CheckCells cells, Position column, long top) {
    boolean hollow = bore(cells).hollow().contains(column);
    long count = 0;
    for (long y = top + 1; count < bore(cells).minCover(); y++) {
      var at = new Position(column.x(), y, column.z());
      if (bore(cells).planned().contains(at)) {
        return count + 1;
      }
      Optional<BlockState> there = cells.block(at);
      if (hollow && count == 0 && there.filter(CheckBore::loose).isPresent()) {
        continue;
      }
      if (there.filter(CheckBore::covers).isEmpty()) {
        break;
      }
      count++;
    }
    return count;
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
          && cells.block(at).filter(TunnelRows::falls).isPresent()) {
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
          && cells.block(above).filter(TunnelRows::falls).isPresent()) {
        fallen.add(above);
      }
    }
    return List.copyOf(fallen);
  }

  private static boolean falls(BlockState state) {
    return FALLING.matcher(state.block()).matches();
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
