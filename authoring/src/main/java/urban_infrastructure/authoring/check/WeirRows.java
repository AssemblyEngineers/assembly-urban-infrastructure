package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.up;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// The rows of a weir, on the cells as they are once it is built. The game's water falls and flows
/// through a weir, so these hold where that water can get. The last stands in place of the row that
/// no water changes, since the weir takes water away where its own columns stand.
final class WeirRows {
  static final List<CheckRow> ROWS =
      List.of(
          new CheckRow(
              "drop_walled",
              "Water over the crest and down the drop is held on both sides, and ahead wherever it"
                  + " lands.",
              WeirRows::open),
          new CheckRow(
              "drop_floored",
              "Under every cell that water may be in is a floor, the water that falls or the lower"
                  + " water.",
              WeirRows::bottomless),
          new CheckRow(
              "walls_whole",
              "Every column of the walls, sill and floor is whole blocks that hold water, from its"
                  + " bottom to its top.",
              WeirRows::broken),
          new CheckRow(
              "crest_only_spill", "The upper water leaves only over the crest.", WeirRows::around),
          new CheckRow(
              "water_as_stated",
              "The weir writes no water, and takes none away but where its own columns stand.",
              WeirRows::unstated));

  private WeirRows() {}

  private static List<Position> open(CheckCells cells) {
    var failing = new ArrayList<Position>();
    CheckWeir weir = cells.members().weir().orElse(null);
    if (weir == null) {
      return failing;
    }
    for (Position at : weir.path()) {
      // Water that falls goes straight down, so nothing has to hold it ahead or behind.
      boolean falling = falls(weir, up(at, -1));
      for (Position next : CheckCells.beside(at)) {
        boolean sideways = sideways(weir.forward(), at, next);
        if ((sideways || !falling)
            && !weir.path().contains(next)
            && !holds(cells, weir, next)
            && !(weir.crest().contains(at) && weir.upper().test(next))
            && !overThePool(weir, next)) {
          failing.add(next);
        }
      }
    }
    return failing;
  }

  /// Whether a cell is on the lower water's surface, where water that runs onto it stops.
  private static boolean overThePool(CheckWeir weir, Position at) {
    return weir.lower().test(up(at, -1)) && !weir.lower().test(at);
  }

  private static boolean falls(CheckWeir weir, Position below) {
    return weir.path().contains(below) || weir.lower().test(below);
  }

  private static boolean sideways(Side forward, Position at, Position next) {
    return forward == Side.EAST || forward == Side.WEST ? next.z() != at.z() : next.x() != at.x();
  }

  private static List<Position> bottomless(CheckCells cells) {
    var failing = new ArrayList<Position>();
    CheckWeir weir = cells.members().weir().orElse(null);
    if (weir == null) {
      return failing;
    }
    for (Position at : weir.path()) {
      Position below = up(at, -1);
      if (!falls(weir, below) && !holds(cells, weir, below)) {
        failing.add(below);
      }
    }
    return failing;
  }

  private static List<Position> broken(CheckCells cells) {
    var failing = new ArrayList<Position>();
    CheckWeir weir = cells.members().weir().orElse(null);
    if (weir == null) {
      return failing;
    }
    weir.walls()
        .forEach((column, run) -> {
          for (long y = run.bottom(); y <= run.top(); y++) {
            Position at = up(column, y);
            LoweredCell cell = cells.set().get(at);
            if (cell == null || !weir.seals().test(cell.state())) {
              failing.add(at);
            }
          }
        });
    return failing;
  }

  private static List<Position> around(CheckCells cells) {
    var failing = new ArrayList<Position>();
    CheckWeir weir = cells.members().weir().orElse(null);
    if (weir == null) {
      return failing;
    }
    var next = new ArrayList<>(weir.upstream());
    var reached = new HashSet<>(next);
    for (int i = 0; i < next.size(); i++) {
      for (Position at : onward(next.get(i))) {
        Position column = up(at, -at.y());
        if (!weir.around().contains(column)
            || at.y() < weir.depth()
            || weir.crest().contains(at)
            || holds(cells, weir, at)
            || !reached.add(at)) {
          continue;
        }
        if (weir.downstream().contains(column)) {
          failing.add(at);
        } else {
          next.add(at);
        }
      }
    }
    return failing;
  }

  private static List<Position> unstated(CheckCells cells) {
    var failing = new ArrayList<Position>();
    CheckWeir weir = cells.members().weir().orElse(null);
    if (weir == null) {
      return failing;
    }
    Set<Position> touched = cells.touched();
    for (Position at : touched) {
      boolean was = cells.block(at).filter(WeirRows::stands).isPresent();
      boolean is = finished(cells, at).filter(WeirRows::stands).isPresent();
      if (is && !was) {
        failing.add(at);
      }
      if (was
          && !is
          && !weir.walls().containsKey(up(at, -at.y()))
          && !cells.givesBack(at)
          && !weir.path().contains(at)) {
        failing.add(at);
      }
    }
    return failing;
  }

  /// Whether a block holds water that stays. Water that flows comes from a source elsewhere and is
  /// the game's, so the row does not ask about it.
  private static boolean stands(BlockState state) {
    return CheckCells.holdsWater(state)
        && !(state.block().equals("minecraft:water") && !state.property("level", "0").equals("0"));
  }

  private static Optional<BlockState> finished(CheckCells cells, Position at) {
    LoweredCell set = cells.set().get(at);
    if (set != null) {
      return Optional.of(set.state());
    }
    return cells.removed().contains(at) ? Optional.empty() : cells.block(at);
  }

  /// Whether water gets no further at a cell once the weir is built: the dam fills it, the weir
  /// sets a whole block there, or the ground it leaves there is tight.
  private static boolean holds(CheckCells cells, CheckWeir weir, Position at) {
    if (weir.dam().test(at)) {
      return true;
    }
    LoweredCell set = cells.set().get(at);
    return set != null
        ? weir.seals().test(set.state())
        : weir.tight().at(cell -> finished(cells, cell), at);
  }

  /// Where water goes from a cell: to its four sides and down.
  private static List<Position> onward(Position at) {
    var onward = new ArrayList<>(CheckCells.beside(at));
    onward.add(up(at, -1));
    return onward;
  }
}
