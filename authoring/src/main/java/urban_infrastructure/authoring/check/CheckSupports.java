package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.air;
import static urban_infrastructure.authoring.check.CheckCells.beside;
import static urban_infrastructure.authoring.check.CheckCells.faces;
import static urban_infrastructure.authoring.check.CheckCells.holdsWater;
import static urban_infrastructure.authoring.check.CheckCells.plant;
import static urban_infrastructure.authoring.check.CheckCells.up;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LongSummaryStatistics;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.CheckMembers.Bearing;

/// The rows about what holds a structure up.
final class CheckSupports {
  /// How many blocks of rock, one under the other, make the ground bear.
  private static final int BEARING_DEEP = 3;

  /// The row about the form of a leg, which each structure that has supports runs.
  static final CheckRow KEPT_SIZE =
      new CheckRow(
          "supports_keep_their_size",
          "A leg is a rectangle of the size its type gives it, whole in each column from its top"
              + " down to the ground that the column stands on, but where the carried deck or a part"
              + " that ranks no lower holds a block, and where a leg that would stand in the road,"
              + " stick out from under the deck, miss what it holds or take a column of another"
              + " fixed support follows the line instead.",
          CheckSupports::wrongSize);

  private CheckSupports() {}

  /// The lowest cells of the columns of supports and abutments that do not reach bearing, and the
  /// cells of the caps and steps that nothing holds. A support that may end in the air is not asked
  /// about its columns.
  static Set<Position> unsupported(CheckCells cells) {
    var columns = new TreeMap<Integer, Set<Position>>();
    var caps = new TreeMap<Integer, Set<Position>>();
    var steps = new TreeMap<Position, Integer>();
    for (Position at : cells.set().keySet()) {
      cells
          .support(at)
          .ifPresent(of -> {
            if (of.step()) {
              steps.put(at, of.rank());
              return;
            }
            var into = of.cap() ? caps : columns;
            into.computeIfAbsent(of.rank(), _ -> new HashSet<>()).add(at);
          });
    }

    Map<Integer, Bearing> bearings = bearings(cells);
    var unsupported = new TreeSet<Position>();
    columns.forEach((rank, column) -> {
      Bearing bearing = bearings.getOrDefault(rank, Bearing.ROCK);
      if (bearing != Bearing.NONE) {
        unsupported.addAll(gaps(cells, rank, column, bearing));
      }
    });
    caps.forEach((rank, cap) ->
        unsupported.addAll(
            loose(
                cells,
                cap,
                columns.getOrDefault(rank, Set.of()),
                bearings.getOrDefault(rank, Bearing.ROCK))));
    unsupported.addAll(looseSteps(cells, steps, bearings));
    unsupported.addAll(cutShort(cells));
    return unsupported;
  }

  /// The blocks that leave a leg short of the rectangle of its size. A leg whose rectangle is not
  /// of that size, or that has a block of its column outside it, fails with all its blocks. Each
  /// column of the rectangle is followed from the top of the leg down: a block that nothing holds
  /// is missing where what stands above it is the structure's, and below the ground that the column
  /// stands on nothing is asked. A column with nothing of the structure at its top has to have
  /// natural ground there. A leg that sets no block has nothing to measure.
  static Set<Position> wrongSize(CheckCells cells) {
    var wrong = new TreeSet<Position>();
    for (CheckMembers.Support support : cells.members().supports()) {
      support
          .rectangle()
          .filter(_ -> !support.cells().isEmpty())
          .ifPresent(rectangle -> wrong.addAll(wrongSize(cells, support, rectangle)));
    }
    return wrong;
  }

  private static Collection<Position> wrongSize(
      CheckCells cells, CheckMembers.Support support, CheckMembers.Rectangle rectangle) {
    if (!sized(rectangle, support.column())) {
      return support.cells();
    }

    int rank = CheckCells.rank(support.entry());
    long foot = support.foot().orElse(Long.MIN_VALUE);
    var missing = new ArrayList<Position>();
    for (Position column : rectangle.columns()) {
      var top = new Position(column.x(), rectangle.top(), column.z());
      Position at = top;
      while (at.y() >= foot && ofTheStructure(cells, at, rank)) {
        at = up(at, -1);
      }
      boolean held = at.equals(top) ? onGround(cells, at) : heldByTheWorld(cells, at);
      if (at.y() >= foot && !held) {
        missing.add(at);
      }
    }
    return missing;
  }

  /// Whether the columns of a rectangle make one of its size, with every block of the leg's column
  /// in them.
  private static boolean sized(CheckMembers.Rectangle rectangle, Set<Position> column) {
    Set<Position> columns = rectangle.columns();
    if (columns.size() != rectangle.wide() * rectangle.thick()) {
      return false;
    }
    LongSummaryStatistics x = columns.stream().mapToLong(Position::x).summaryStatistics();
    LongSummaryStatistics z = columns.stream().mapToLong(Position::z).summaryStatistics();
    long alongX = x.getMax() - x.getMin() + 1;
    long alongZ = z.getMax() - z.getMin() + 1;
    boolean sides =
        alongX == rectangle.wide() && alongZ == rectangle.thick()
            || alongX == rectangle.thick() && alongZ == rectangle.wide();
    return sides
        && column.stream().allMatch(at -> columns.contains(new Position(at.x(), 0, at.z())));
  }

  /// Whether a part of the structure that may take a block of a leg of a rank, the carried deck, or
  /// a structure beside that the leg's end leaves it to, has this one.
  private static boolean ofTheStructure(CheckCells cells, Position at, int rank) {
    return cells.set().containsKey(at) && cells.rank(at).orElse(rank) >= rank
        || cells.request().carried().contains(at)
        || cells.members().shared().contains(at);
  }

  /// Whether the world holds a block that the plan leaves at a place. It counts even where a part
  /// of a lower rank is laid through it, as a brace is through rock.
  private static boolean heldByTheWorld(CheckCells cells, Position at) {
    return !cells.removed().contains(at)
        && cells
            .block(at)
            .map(state -> !air(state) && !holdsWater(state) && !plant(state))
            .orElse(true);
  }

  /// The lowest cells of the columns of legs that end in the air higher than they reach, with no
  /// firm ground to end them. A leg goes down as far as the lowest ground under one station of it
  /// lets it, so a column that ends level with one that stands on ground is ended by it too.
  private static List<Position> cutShort(CheckCells cells) {
    var cut = new ArrayList<Position>();
    for (CheckMembers.Support support : cells.members().supports()) {
      if (support.foot().isEmpty()) {
        continue;
      }
      var ends = new HashMap<Position, Position>();
      for (Position at : support.column()) {
        ends.merge(
            new Position(at.x(), 0, at.z()),
            at,
            (one, other) -> one.y() <= other.y() ? one : other);
      }
      var standing = new HashSet<Long>();
      var hanging = new ArrayList<Position>();
      for (Position end : ends.values()) {
        if (endsOnGround(cells, end, support.foot().getAsLong())) {
          standing.add(end.y());
        } else {
          hanging.add(end);
        }
      }
      hanging.stream().filter(end -> !standing.contains(end.y())).forEach(cut::add);
    }
    return cut;
  }

  /// Whether a column that ends in the air reaches its foot, or firm ground first: it stands on the
  /// ground, or it or what of the whole is under it has taken the ground's place.
  private static boolean endsOnGround(CheckCells cells, Position end, long foot) {
    Position at = end;
    while (at.y() > foot) {
      if (bears(cells, at, Bearing.GROUND)) {
        return true;
      }
      if (!cells.whole(up(at, -1))) {
        return grounded(cells, at, Bearing.GROUND);
      }
      at = up(at, -1);
    }
    return true;
  }

  /// What the columns of each rank stand on: those of each entry of the type's supports, and of the
  /// abutments.
  private static Map<Integer, Bearing> bearings(CheckCells cells) {
    var bearings = new HashMap<Integer, Bearing>();
    for (CheckMembers.Support support : cells.members().supports()) {
      bearings.put(CheckCells.rank(support.entry()), support.bearing());
    }
    // An abutment's rank is below every support's.
    bearings.put(CheckCells.ABUTMENT, cells.members().asked().abutments());
    return bearings;
  }

  /// The lowest cells of the columns of one support, or of the abutments, that have a gap under
  /// them. A column goes down through the other cells of the whole to the first block of the world,
  /// which has to bear.
  private static List<Position> gaps(
      CheckCells cells, int rank, Set<Position> column, Bearing bearing) {
    var gaps = new ArrayList<Position>();
    for (Position at : column) {
      if (!column.contains(up(at, -1)) && !grounded(cells, at, bearing)) {
        gaps.add(at);
      }
    }
    if (CheckCells.abutment(rank)) {
      gaps.removeIf(at -> leans(cells, column, at, bearing));
    }
    return gaps;
  }

  /// Whether a column of an abutment that ends short of rock rests on ground all the same: what is
  /// directly under it is natural ground and no plant, and it shares a side with a column of the
  /// abutment that does reach rock.
  private static boolean leans(
      CheckCells cells, Set<Position> abutments, Position lowest, Bearing bearing) {
    return onGround(cells, ground(cells, lowest))
        && beside(lowest).stream()
            .anyMatch(next -> abutments.contains(next) && grounded(cells, next, bearing));
  }

  /// Whether a block is natural ground that the plan leaves where it is.
  static boolean onGround(CheckCells cells, Position at) {
    return !cells.removed().contains(at)
        && !cells.request().world().built().contains(at)
        && cells.block(at).filter(state -> solid(cells, state)).isPresent();
  }

  /// Natural ground that a column can rest on: no air, water or plant, which a table of natural
  /// blocks may hold too.
  private static boolean solid(CheckCells cells, BlockState state) {
    return cells.request().world().natural().test(state.block())
        && !air(state)
        && !holdsWater(state)
        && !plant(state);
  }

  /// The cells of the stretches of one support's caps that nothing holds. A stretch is held by a
  /// column of its support that it shares a face with, by the deck or the rest of the structure
  /// above it, or by bearing rock that it lies on. Where the support has no column at all, the deck
  /// or the structure above holds a stretch only with bearing rock close by.
  private static List<Position> loose(
      CheckCells cells, Set<Position> cap, Set<Position> columns, Bearing bearing) {
    var loose = new ArrayList<Position>();
    var seen = new HashSet<Position>();
    for (Position start : cap) {
      if (!seen.add(start)) {
        continue;
      }
      var stretch = new ArrayList<Position>(List.of(start));
      for (int i = 0; i < stretch.size(); i++) {
        for (Position next : faces(stretch.get(i))) {
          if (cap.contains(next) && seen.add(next)) {
            stretch.add(next);
          }
        }
      }
      boolean held =
          stretch.stream().anyMatch(at -> onBearing(cells, at, bearing))
              || (columns.isEmpty()
                  ? stretch.stream().anyMatch(at -> under(cells, cap, at))
                      && byBearing(cells, stretch, bearing)
                      && stretch.stream().noneMatch(at -> overWater(cells, at))
                  : stretch.stream()
                      .anyMatch(at ->
                          under(cells, cap, at) || faces(at).stream().anyMatch(columns::contains)));
      if (!held) {
        loose.addAll(stretch);
      }
    }
    return loose;
  }

  /// The cells of the stretches of steps that nothing holds. The steps of two legs or of two
  /// supports make one stretch where they share a face. A stretch is held by anything of the whole
  /// that it shares a face with and that is no step: a column, whether of its own leg or another, a
  /// cap, the deck or another part. Bearing rock that it lies on holds it too.
  private static List<Position> looseSteps(
      CheckCells cells, Map<Position, Integer> steps, Map<Integer, Bearing> bearings) {
    var loose = new ArrayList<Position>();
    var seen = new HashSet<Position>();
    for (Position start : steps.keySet()) {
      if (!seen.add(start)) {
        continue;
      }
      var stretch = new ArrayList<Position>(List.of(start));
      boolean held = false;
      for (int i = 0; i < stretch.size(); i++) {
        Position at = stretch.get(i);
        held |= onBearing(cells, at, bearings.getOrDefault(steps.get(at), Bearing.ROCK));
        for (Position next : faces(at)) {
          if (!steps.containsKey(next)) {
            held |= cells.whole(next);
          } else if (seen.add(next)) {
            stretch.add(next);
          }
        }
      }
      if (!held) {
        loose.addAll(stretch);
      }
    }
    return loose;
  }

  /// Whether a cell of a cap is under the deck or a cell of the structure that is no cap of its
  /// support.
  private static boolean under(CheckCells cells, Set<Position> cap, Position at) {
    Position above = up(at, 1);
    return cells.whole(above) && !cap.contains(above);
  }

  /// Whether ground that bears stands beside or under a stretch of a cap, within one block sideways
  /// of its cells, at the height of the block under its lowest cell or one below that. A support
  /// whose legs were all left out stands this close to it.
  private static boolean byBearing(CheckCells cells, List<Position> stretch, Bearing bearing) {
    long lowest = stretch.stream().mapToLong(Position::y).min().orElseThrow();
    for (Position at : stretch) {
      for (long x = at.x() - 1; x <= at.x() + 1; x++) {
        for (long z = at.z() - 1; z <= at.z() + 1; z++) {
          if (stays(cells, new Position(x, lowest - 1, z), bearing)
              || stays(cells, new Position(x, lowest - 2, z), bearing)) {
            return true;
          }
        }
      }
    }
    return false;
  }

  /// Whether a block of ground that bears stays where it is, with neither deck nor structure in its
  /// place.
  private static boolean stays(CheckCells cells, Position at, Bearing bearing) {
    return !cells.whole(at) && deep(cells, at, bearing);
  }

  /// Whether what a cell of a cap is over, past the air under it, holds water.
  private static boolean overWater(CheckCells cells, Position at) {
    Position under = ground(cells, at);
    long bottom = cells.request().world().bottom();
    while (under.y() >= bottom
        && (cells.removed().contains(under)
            || cells.block(under).filter(CheckCells::air).isPresent())) {
      under = up(under, -1);
    }
    return cells.block(under).filter(CheckCells::holdsWater).isPresent();
  }

  /// Whether ground that bears lies directly under a cell.
  private static boolean onBearing(CheckCells cells, Position at, Bearing bearing) {
    return !cells.whole(up(at, -1)) && grounded(cells, at, bearing);
  }

  /// Whether a cell lies directly on natural ground, rock or not. A deck that does is held, its own
  /// or a carried one, and holds what is joined to it.
  private static boolean lies(CheckCells cells, Position at) {
    Position under = up(at, -1);
    return !cells.whole(under) && onGround(cells, under);
  }

  /// The first block under a cell that is no cell of the whole.
  private static Position ground(CheckCells cells, Position at) {
    Position under = up(at, -1);
    while (cells.whole(under)) {
      under = up(under, -1);
    }
    return under;
  }

  static boolean grounded(CheckCells cells, Position lowest, Bearing bearing) {
    return deep(cells, ground(cells, lowest), bearing);
  }

  /// Whether a block bears with as many under it as bearing asks for: three of rock, or one of firm
  /// ground.
  static boolean deep(CheckCells cells, Position top, Bearing bearing) {
    int most = bearing == Bearing.ROCK ? BEARING_DEEP : 1;
    for (int deep = 0; deep < most; deep++) {
      if (!bears(cells, up(top, -deep), bearing)) {
        return false;
      }
    }
    return true;
  }

  private static boolean bears(CheckCells cells, Position at, Bearing bearing) {
    CheckWorld world = cells.request().world();
    if (at.y() < world.bottom()) {
      return true;
    }
    var table = bearing == Bearing.ROCK ? world.bears() : world.firm();
    return !cells.removed().contains(at)
        && !world.built().contains(at)
        && cells.block(at).filter(state -> table.test(state.block())).isPresent();
  }

  /// The set cells that no path through faces joins to a column of a support or an abutment, or to
  /// the ground that stands for a column of a support that sets nothing there. A support that may
  /// end in the air holds only where its lowest cell stands on firm ground. Cells that no column
  /// holds are held too where they rest on natural ground and a cell of a deck is among them, as a
  /// deck on a rim is, or where they join a carried deck that lies on natural ground. The path may
  /// run through the carried deck. A type that lets its cells float fails none.
  ///
  /// The blocks of the carried deck along the stretch that hang free are given too, as [#hanging]
  /// has them. Cells that hang with a piece of the stretch that something there holds pass with it.
  static List<Position> floating(CheckCells cells) {
    if (cells.members().asked().floating()) {
      return List.of();
    }
    var reached = new HashSet<Position>();
    reachFromColumns(cells, reached);
    for (Position at : new TreeSet<>(cells.request().carriedStretch())) {
      if (!reached.contains(at) && lies(cells, at)) {
        reach(cells, at, reached);
      }
    }
    // The ground is read only under what no column holds, so that a change to it elsewhere under
    // the structure leaves the solve current.
    // Of the carried deck, only the stretch is tried for resting on ground, so that nothing is read
    // under the deck elsewhere.
    var whole = new TreeSet<Position>(cells.set().keySet());
    whole.addAll(cells.request().carriedStretch());
    var loose = new HashSet<Position>();
    for (Position at : whole) {
      if (!reached.contains(at) && lies(cells, at)) {
        List<Position> piece = reach(cells, at, reached);
        if (piece.stream().noneMatch(cells::ofADeck)) {
          loose.addAll(piece);
        }
      }
    }
    // Before the failing cells are counted, so that what hangs with a stretch that the world holds
    // is not among them.
    List<Position> hanging = hanging(cells, reached);
    var failing =
        new ArrayList<Position>(
            cells.set().keySet().stream()
                .filter(at -> !reached.contains(at) || loose.contains(at))
                .toList());
    failing.addAll(hanging);
    return failing;
  }

  /// The pieces with a block of the carried deck along the stretch that nothing holds: no support,
  /// no block of the world that stays, and neither the deck beyond the stretch nor the ground that
  /// the element stands on. The world is read beside such a piece only.
  private static List<Position> hanging(CheckCells cells, Set<Position> reached) {
    var hanging = new ArrayList<Position>();
    for (Position at : new TreeSet<>(cells.request().carriedStretch())) {
      if (reached.contains(at)) {
        continue;
      }
      List<Position> piece = reach(cells, at, reached);
      if (piece.stream().noneMatch(one -> heldOutside(cells, one))) {
        hanging.addAll(piece);
      }
    }
    return hanging;
  }

  /// Whether something that is no support of the structure holds a block of the carried deck or of
  /// what hangs with it.
  private static boolean heldOutside(CheckCells cells, Position at) {
    CheckRequest request = cells.request();
    boolean beyond = request.carried().contains(at) && !request.carriedStretch().contains(at);
    return beyond
        || request.carriedGrounded().contains(at)
        || faces(at).stream().anyMatch(next -> !cells.whole(next) && standing(cells, next));
  }

  /// Whether the world holds a block at a place that the plan leaves there.
  private static boolean standing(CheckCells cells, Position at) {
    return !cells.removed().contains(at)
        && cells.block(at).filter(state -> !air(state)).isPresent();
  }

  /// Adds to `reached` what the supports and abutments hold, what a structure beside fills of them
  /// with it.
  private static void reachFromColumns(CheckCells cells, Set<Position> reached) {
    reachFromShared(cells, reached);
    var hanging = new HashSet<Position>();
    var standing = new HashSet<Position>();
    for (CheckMembers.Support support : cells.members().supports()) {
      (support.bearing() == Bearing.NONE ? hanging : standing).addAll(support.cells());
    }
    hanging.removeAll(standing);
    for (Position at : cells.set().keySet()) {
      if (cells.support(at).filter(of -> !of.cap()).isPresent()
          && (!hanging.contains(at)
              || !hanging.contains(up(at, -1)) && grounded(cells, at, Bearing.GROUND))) {
        reach(cells, at, reached);
      }
    }
    for (CheckMembers.Support support : cells.members().supports()) {
      Bearing bearing = support.bearing() == Bearing.ROCK ? Bearing.ROCK : Bearing.GROUND;
      for (Position head : support.heads()) {
        if (deep(cells, head, bearing)) {
          faces(head).stream().filter(cells::whole).forEach(at -> reach(cells, at, reached));
          if (cells.whole(head)) {
            reach(cells, head, reached);
          }
        }
      }
    }
  }

  /// Adds to `reached` what a structure beside fills of the ends and the ground carries.
  private static void reachFromShared(CheckCells cells, Set<Position> reached) {
    for (Position at : cells.members().shared()) {
      if (!cells.set().containsKey(at) && grounded(cells, at, Bearing.GROUND)) {
        reach(cells, at, reached);
      }
    }
  }

  /// Adds to `reached` the cells that faces join to `from`, and gives those it added.
  private static List<Position> reach(CheckCells cells, Position from, Set<Position> reached) {
    var added = new ArrayList<Position>();
    if (reached.add(from)) {
      added.add(from);
    }
    for (int i = 0; i < added.size(); i++) {
      for (Position face : faces(added.get(i))) {
        if (cells.whole(face) && reached.add(face)) {
          added.add(face);
        }
      }
    }
    return added;
  }
}
