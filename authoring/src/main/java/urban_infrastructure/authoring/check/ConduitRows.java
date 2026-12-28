package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.air;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.assemblyengine.extension.api.space.Position;

/// The rows of a conduit, beside those of each structure. A conduit is held to what a tunnel is,
/// with the other conduits closing its lining where they meet, and to the rows of its own: its
/// junctions are open, it keeps its distance from a conduit that it crosses, its shafts reach the
/// ground and a drain never rises.
final class ConduitRows {
  private static final Set<String> AS_A_TUNNEL =
      Set.of("clear_space", "opening_kept", "liquid_kept_out", "falling_blocks_stay");

  static final List<CheckRow> ROWS =
      Stream.concat(
              TunnelRows.ROWS.stream().filter(row -> AS_A_TUNNEL.contains(row.name())),
              Stream.of(
                  new CheckRow(
                      "lining_continuous",
                      "The lining of this conduit or another closes every face of the clear space but"
                          + " an end that opens into the air.",
                      ConduitRows::open),
                  new CheckRow(
                      "cover",
                      "Over the lining lie as many solid blocks as min_cover asks, but under a shaft"
                          + " and near an open end.",
                      ConduitRows::thin),
                  new CheckRow(
                      "junctions_open",
                      "No lining block stands in the clear space of another conduit.",
                      ConduitRows::blocked),
                  new CheckRow(
                      "crossings_separated",
                      "Where the clear spaces of two conduits touch, their floors are no more than a"
                          + " block apart.",
                      ConduitRows::crossed),
                  new CheckRow(
                      "shafts_reach_the_surface",
                      "Each shaft is clear up to its cover, no ground lies over that, and a ladder in"
                          + " it reaches from the floor to the cover.",
                      ConduitRows::buried),
                  new CheckRow(
                      "drain_never_rises",
                      "A drain never rises along its path.",
                      ConduitRows::rises)))
          .toList();

  private ConduitRows() {}

  private static CheckConduit conduit(CheckCells cells) {
    return cells.request().conduit().orElseThrow();
  }

  private static List<Position> open(CheckCells cells) {
    Set<Position> closed = conduit(cells).closed();
    return TunnelRows.open(cells).stream().filter(at -> !closed.contains(at)).toList();
  }

  private static List<Position> thin(CheckCells cells) {
    Set<Position> allowed = conduit(cells).thin();
    return TunnelRows.thin(cells).stream()
        .filter(at -> !allowed.contains(new Position(at.x(), 0, at.z())))
        .toList();
  }

  private static List<Position> blocked(CheckCells cells) {
    var blocked = new LinkedHashSet<Position>();
    for (Set<Position> peer : conduit(cells).peers()) {
      peer.stream()
          .filter(at -> cells.set().containsKey(at) && !air(cells.set().get(at).state()))
          .forEach(blocked::add);
    }
    return List.copyOf(blocked);
  }

  private static List<Position> crossed(CheckCells cells) {
    Set<Position> own = conduit(cells).clear();
    var crossed = new LinkedHashSet<Position>();
    for (Set<Position> peer : conduit(cells).peers()) {
      for (Position at : own) {
        long floor = floor(own, at);
        boolean apart =
            Stream.concat(Stream.of(at), CheckCells.faces(at).stream())
                .filter(peer::contains)
                .anyMatch(next -> Math.abs(floor(peer, next) - floor) > 1);
        if (apart) {
          crossed.add(at);
        }
      }
    }
    return List.copyOf(crossed);
  }

  /// The lowest block of the unbroken run of a column that a block of a clear space is in.
  private static long floor(Set<Position> clear, Position at) {
    long y = at.y();
    while (clear.contains(new Position(at.x(), y - 1, at.z()))) {
      y--;
    }
    return y;
  }

  /// The blocks of a shaft that are not clear, the blocks of a cover or a ladder that are missing
  /// and the natural ground that lies over a cover.
  private static List<Position> buried(CheckCells cells) {
    var buried = new ArrayList<Position>();
    for (CheckConduit.Shaft shaft : conduit(cells).shafts()) {
      for (Position at : shaft.clear()) {
        boolean fitted = cells.set().containsKey(at);
        if (!fitted
            && !cells.removed().contains(at)
            && !cells.block(at).filter(CheckCells::air).isPresent()) {
          buried.add(at);
        }
      }
      buried.addAll(gaps(cells, shaft.ladder()));
      for (Position at : shaft.cover()) {
        if (!cells.set().containsKey(at) || air(cells.set().get(at).state())) {
          buried.add(at);
          continue;
        }
        var above = CheckCells.up(at, 1);
        boolean ground =
            !cells.removed().contains(above)
                && cells
                    .block(above)
                    .filter(CheckBore::covers)
                    .filter(state -> cells.request().world().natural().test(state.block()))
                    .isPresent();
        if (ground) {
          buried.add(above);
        }
      }
    }
    return buried;
  }

  /// The rungs of a ladder that are missing, and the block under the lowest where a passage runs on
  /// there, over which nothing reaches the ladder.
  private static List<Position> gaps(CheckCells cells, List<Position> ladder) {
    var gaps = new ArrayList<Position>();
    for (Position at : ladder) {
      if (!cells.set().containsKey(at) || air(cells.set().get(at).state())) {
        gaps.add(at);
      }
    }
    if (!ladder.isEmpty()) {
      var under = CheckCells.up(ladder.getFirst(), -1);
      boolean passage = conduit(cells).peers().stream().anyMatch(peer -> peer.contains(under));
      if (passage || cells.removed().contains(under)) {
        gaps.add(under);
      }
    }
    return gaps;
  }

  private static List<Position> rises(CheckCells cells) {
    List<Position> line = conduit(cells).drain();
    var rises = new ArrayList<Position>();
    for (int station = 1; station < line.size(); station++) {
      if (line.get(station).y() > line.get(station - 1).y()) {
        rises.add(line.get(station));
      }
    }
    return rises;
  }
}
