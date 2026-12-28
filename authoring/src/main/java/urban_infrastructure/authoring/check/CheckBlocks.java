package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.air;
import static urban_infrastructure.authoring.check.CheckCells.contains;
import static urban_infrastructure.authoring.check.CheckCells.holdsWater;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.KeepOut;

/// The rows about where a structure's cells are and which blocks they take.
final class CheckBlocks {
  private CheckBlocks() {}

  /// The set cells in the clear height over a roadway or a water. The columns of supports and
  /// abutments stand in water, which a structure that may not have them there has to see to when it
  /// places them. Their caps do not, and nor does a column of a support with `bearing = none` that
  /// ends in the air over water.
  static List<Position> inClearance(CheckCells cells) {
    var inside = new ArrayList<Position>();
    for (CheckClearance road : cells.request().roads()) {
      inside.addAll(above(cells, road));
    }
    var hanging = new HashSet<Integer>();
    cells.members().supports().stream()
        .filter(support -> support.bearing() == CheckMembers.Bearing.NONE)
        .forEach(support -> hanging.add(CheckCells.rank(support.entry())));
    for (CheckClearance water : cells.request().water()) {
      for (Position surface : water.cells()) {
        for (long height = 1; height <= water.clear(); height++) {
          Position at = CheckCells.up(surface, height);
          boolean entersWater =
              column(cells, at)
                  && !(hanging.contains(cells.support(at).orElseThrow().rank())
                      && endsAbove(cells, at, surface));
          if (cells.set().containsKey(at) && !entersWater) {
            inside.add(at);
          }
        }
      }
    }
    return inside;
  }

  private static boolean column(CheckCells cells, Position at) {
    return cells.support(at).filter(of -> !of.cap()).isPresent();
  }

  /// Whether the column of a support that a cell is of ends in the air over a water surface: down
  /// from the cell its blocks stop above the surface and out of any water, with only air between.
  private static boolean endsAbove(CheckCells cells, Position at, Position surface) {
    long y = at.y();
    while (y > surface.y() && column(cells, CheckCells.up(surface, y - surface.y()))) {
      y--;
    }
    if (cells
        .block(CheckCells.up(surface, y + 1 - surface.y()))
        .filter(CheckCells::holdsWater)
        .isPresent()) {
      return false;
    }
    for (; y > surface.y(); y--) {
      Position between = CheckCells.up(surface, y - surface.y());
      boolean empty =
          !cells.set().containsKey(between)
              && (cells.removed().contains(between)
                  || cells.block(between).filter(CheckCells::air).isPresent());
      if (!empty) {
        return false;
      }
    }
    return !column(cells, surface);
  }

  /// What is left and what is needed at the place where [#inClearance] finds the fewest blocks
  /// clear, a road's place before water's where they are as near.
  static String leastRoom(CheckCells cells) {
    var inside = new HashSet<>(inClearance(cells));
    String least = "";
    long fewest = Long.MAX_VALUE;
    var below = new ArrayList<>(cells.request().roads());
    below.addAll(cells.request().water());
    for (int i = 0; i < below.size(); i++) {
      CheckClearance under = below.get(i);
      for (Position surface : under.cells()) {
        for (long left = 0; left < Math.min(under.clear(), fewest); left++) {
          if (inside.contains(CheckCells.up(surface, left + 1))) {
            fewest = left;
            least =
                "The least room is "
                    + left
                    + (left == 1 ? " block" : " blocks")
                    + (i < cells.request().roads().size() ? " over a road" : " over water")
                    + ", which needs "
                    + under.clear()
                    + ".";
          }
        }
      }
    }
    return least;
  }

  private static List<Position> above(CheckCells cells, CheckClearance under) {
    var above = new ArrayList<Position>();
    for (Position surface : under.cells()) {
      for (long height = 1; height <= under.clear(); height++) {
        Position at = CheckCells.up(surface, height);
        if (cells.set().containsKey(at)) {
          above.add(at);
        }
      }
    }
    return above;
  }

  /// The cells, set or cleared, in a keep box, a protection or a roadway, those that are a block of
  /// the carried deck or one the snapshot lacks, and the set cells whose block the structure may
  /// not replace. A cell that only gives back the structure's own block may be in a box or a
  /// roadway, since a structure is moved out of one so.
  static List<Position> forbidden(CheckCells cells) {
    KeepOut keepOut = cells.request().keepOut();
    var boxes = new ArrayList<Box>(keepOut.keep());
    boxes.addAll(keepOut.protections());

    var forbidden = new ArrayList<Position>();
    for (Position at : cells.touched()) {
      boolean kept =
          !cells.givesBack(at)
              && (boxes.stream().anyMatch(box -> contains(box, at))
                  || cells.request().roads().stream().anyMatch(road -> road.cells().contains(at)));
      boolean taken =
          cells.request().carried().contains(at)
              || cells.block(at).isEmpty()
              || cells.set().containsKey(at) && !replaceable(cells, at);
      if (kept || taken) {
        forbidden.add(at);
      }
    }
    return forbidden;
  }

  private static boolean replaceable(CheckCells cells, Position at) {
    return cells.request().own().contains(at)
        || cells.block(at).filter(state -> anybodys(cells, state)).isPresent();
  }

  /// Whether a block is one that any structure may take: air, water or natural. A waterlogged block
  /// that somebody built is none of these.
  private static boolean anybodys(CheckCells cells, BlockState state) {
    return air(state)
        || state.block().equals("minecraft:water")
        || cells.request().world().natural().test(state.block());
  }

  /// The cells set or cleared outside the declared box, but for those that only give back the
  /// structure's own blocks, which can lie wherever it stood before.
  static List<Position> outsideBox(CheckCells cells) {
    Box declared = cells.request().declared();
    return cells.touched().stream()
        .filter(at -> !contains(declared, at) && !cells.givesBack(at) && !cells.clearsBeside(at))
        .toList();
  }

  /// The cleared cells that hold a block that is neither one anybody may take nor the structure's
  /// own, and those the snapshot lacks.
  static List<Position> removedOthers(CheckCells cells) {
    return cells.removed().stream()
        .filter(at -> !cells.request().own().contains(at))
        .filter(at -> cells.block(at).filter(state -> anybodys(cells, state)).isEmpty())
        .toList();
  }

  /// The cells where water changes that no column of a support or an abutment displaces, or where
  /// it would change by itself once the plan is applied. A cleared cell may hold no water that is
  /// not the structure's own, unless the plan leaves water there, and it may not be left empty
  /// where [CheckWater] has water form. [#changesWater] judges the set cells. A source that forms
  /// with a way out changes the water around it as well.
  static List<Position> changedWater(CheckCells cells) {
    CheckWater.Formed water = CheckWater.formed(cells);
    Set<Position> formed = water.cells();
    var changed = new ArrayList<Position>();
    for (Position at : cells.removed()) {
      boolean wrong;
      if (cells.request().flooded().contains(at)) {
        wrong = !formed.contains(at) && !CheckWater.kept(cells, at);
      } else {
        wrong =
            formed.contains(at) && !CheckWater.carried(cells, at)
                || !cells.request().own().contains(at)
                    && !cells.request().kind().displacesWater()
                    && cells.block(at).filter(CheckCells::holdsWater).isPresent();
      }
      if (wrong && !cells.set().containsKey(at)) {
        changed.add(at);
      }
    }
    cells
        .set()
        .forEach((at, cell) -> {
          if (cells.request().left().contains(at)) {
            return;
          }
          if (cells
              .block(at)
              .filter(was -> changesWater(cells, formed, at, was, cell.state()))
              .isPresent()) {
            changed.add(at);
          }
        });
    water.pouring().stream().filter(at -> !changed.contains(at)).forEach(changed::add);
    return changed;
  }

  /// Whether setting a cell changes its water in a way that is not a column displacing it, or
  /// leaves water to form there. Only a column may stand where water was or forms, so a guide, a
  /// brace or a cap there fails even where its block is waterlogged, but that a block of fixtures
  /// that can be waterlogged may stand where water forms, and where its own cell holds water, as
  /// may one of a wall that holds water. A block that can be waterlogged is waterlogged exactly
  /// where it keeps a source or one would form. Any other block that holds water may not take a dry
  /// cell, nor make a source of flowing water.
  private static boolean changesWater(
      CheckCells cells, Set<Position> formed, Position at, BlockState was, BlockState is) {
    boolean forms = formed.contains(at);
    if (is.equals(was) && !forms) {
      return false;
    }
    boolean column =
        cells.support(at).filter(of -> !of.cap()).isPresent() || standsInWater(cells, at, is);
    boolean displaced = !forms && cells.request().kind().displacesWater();
    if ((forms || holdsWater(was)) && !column && !displaced && !wettable(cells, at, was, is)) {
      return true;
    }
    if (CheckWater.canHold(is)) {
      return holdsWater(is) != (forms || CheckWater.kept(cells, at));
    }
    if (holdsWater(is)) {
      return !holdsWater(was) || flowing(was);
    }
    return false;
  }

  /// Whether a cell of a wall may stand where water is: one of its body as a column, and of a wall
  /// that holds water also any other part that can be waterlogged, which then has to be. Each part
  /// of a culvert may.
  private static boolean standsInWater(CheckCells cells, Position at, BlockState is) {
    return switch (cells.request().kind()) {
      case WALL -> cells.wall(at);
      case HOLDING_WALL -> cells.wall(at) || CheckWater.canHold(is);
      // The lining and the headwalls take the cells of the bank that they need, water or not.
      case CULVERT -> true;
      default -> false;
    };
  }

  private static boolean wettable(CheckCells cells, Position at, BlockState was, BlockState is) {
    return cells.request().kind() == CheckKind.FIXTURES
        && CheckWater.canHold(is)
        && (!holdsWater(was) || cells.request().own().contains(at));
  }

  private static boolean flowing(BlockState state) {
    return state.block().equals("minecraft:water") && !state.property("level", "0").equals("0");
  }
}
