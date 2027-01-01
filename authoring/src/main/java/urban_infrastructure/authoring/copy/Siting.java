package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.BridgeTrial;

/// What a new bridge of the type meets on the line where the bridge was found, which the type
/// cannot answer: the water and the paving under it, and the bridge that was read.
final class Siting {
  private final BridgeComparison compared;
  private final BoxReader.Read read;

  /// The lowest block of each column that may not stand in water, of those out of it.
  private final TreeMap<Position, Long> lowest = Scene.byPosition();

  /// The blocks of the copy that stand in water and may not, by id.
  private final TreeMap<Position, String> wet = Scene.byPosition();

  private Siting(BridgeComparison compared, BoxReader.Read read) {
    this.compared = compared;
    this.read = read;
    Set<Position> flooded = flooded();
    compared
        .drawn()
        .forEach((at, laid) -> {
          if (laid.column()) {
            return;
          }
          if (flooded.contains(at) || BridgeTrial.water(read.world().apply(at))) {
            wet.put(at, laid.state().block());
          } else {
            lowest.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min);
          }
        });
  }

  /// The built blocks that water would flow back into once they are gone: those with water beside
  /// them, and those joined to one of them at their height.
  private Set<Position> flooded() {
    var flooded = Scene.positions();
    var next = new ArrayDeque<Position>();
    for (Position at : read.scene().built().keySet()) {
      if (beside(at).stream().anyMatch(side -> BridgeTrial.water(read.world().apply(side)))) {
        flooded.add(at);
        next.add(at);
      }
    }
    while (!next.isEmpty()) {
      for (Position side : beside(next.remove())) {
        if (read.scene().built().containsKey(side) && flooded.add(side)) {
          next.add(side);
        }
      }
    }
    return flooded;
  }

  private static List<Position> beside(Position at) {
    return List.of(
        new Position(at.x() - 1, at.y(), at.z()),
        new Position(at.x() + 1, at.y(), at.z()),
        new Position(at.x(), at.y(), at.z() - 1),
        new Position(at.x(), at.y(), at.z() + 1));
  }

  /// The lines that the summary says of the site.
  ///
  /// @param paving the blocks of paving that were read under the bridge
  /// @param overWater the blocks that the site keeps clear over water
  /// @param overRoad the blocks that it keeps clear over a road
  static List<String> of(
      List<Cell> paving,
      BridgeComparison compared,
      BoxReader.Read read,
      long overWater,
      long overRoad) {
    var siting = new Siting(compared, read);
    var lines = new ArrayList<String>();
    siting.water(overWater).ifPresent(lines::add);
    siting.drowned().ifPresent(lines::add);
    siting.paving(paving, overRoad).ifPresent(lines::add);
    lines.add("The bridge that was read has to go before a new one is solved on its line.");
    return lines;
  }

  private Optional<String> water(long keep) {
    var room = OptionalLong.empty();
    for (var column : lowest.entrySet()) {
      OptionalLong here = clear(column.getKey(), column.getValue(), keep);
      if (here.isPresent() && (room.isEmpty() || here.getAsLong() < room.getAsLong())) {
        room = here;
      }
    }
    if (room.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        "The lowest block is "
            + room.getAsLong()
            + " over the water, and this assembly keeps "
            + keep
            + " clear: write clear_over_water = "
            + room.getAsLong()
            + " in settings urban_infrastructure, which holds for the whole assembly.");
  }

  /// The clear blocks between water and the lowest block of a column, where they are fewer than are
  /// kept. The bridge that was read is taken to be gone.
  private OptionalLong clear(Position column, long lowestBlock, long keep) {
    for (long room = 0; room < keep; room++) {
      var at = new Position(column.x(), lowestBlock - 1 - room, column.z());
      String block = read.world().apply(at);
      if (BridgeTrial.water(block)) {
        return OptionalLong.of(room);
      }
      if (!read.scene().built().containsKey(at) && !block.endsWith("air")) {
        break;
      }
    }
    return OptionalLong.empty();
  }

  private Optional<String> drowned() {
    return wet.isEmpty()
        ? Optional.empty()
        : Optional.of(
            "Blocks of the copy that stand in water and are of no leg, footing or abutment: "
                + wet.size()
                + " ("
                + BoxReader.Read.named(wet)
                + "). A bridge displaces water only with those, so a new bridge on this line"
                + " cannot be solved with this type.");
  }

  /// The paving that stays under a new bridge. What the type draws again is copied and is none.
  private Optional<String> paving(List<Cell> paving, long keep) {
    List<Cell> left =
        paving.stream().filter(cell -> cell.at().dy() < 0 && !compared.same(cell)).toList();
    if (left.isEmpty()) {
      return Optional.empty();
    }
    var line =
        new StringBuilder(
            "The paving under the bridge stays: before a new bridge is solved on this line it has"
                + " to go, or be named in crosses.");
    OptionalLong room =
        left.stream()
            .filter(cell -> lowest.containsKey(column(cell.where())))
            .mapToLong(
                cell -> requireNonNull(lowest.get(column(cell.where()))) - cell.where().y() - 1)
            .filter(clear -> clear >= 0)
            .min();
    if (room.isPresent() && room.getAsLong() < keep) {
      line.append(" Named there, it has ")
          .append(room.getAsLong())
          .append(" clear blocks over it, and this assembly keeps ")
          .append(keep)
          .append(" over a road: write clear_over_road = ")
          .append(room.getAsLong())
          .append(" in settings urban_infrastructure, which holds for the whole assembly.");
    }
    return Optional.of(line.toString());
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }
}
