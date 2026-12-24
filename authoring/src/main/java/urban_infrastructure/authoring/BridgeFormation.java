package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.NaturalGround;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The ground a bridge asks of an earthwork that fits it: a row for each column where it meets the
/// ground, and none under a span.
///
/// The columns of each abutment are held at the block under the deck's soffit, with the deck and
/// [#HEADROOM] blocks over it clear, so that the ground beside an end comes up to the deck and no
/// higher. The columns that a support stands in are held at the ground that is there, so that an
/// earthwork neither cuts it from under a leg nor buries the leg.
final class BridgeFormation {
  /// The blocks over a deck that an earthwork leaves open at each abutment.
  static final int HEADROOM = 8;

  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x).thenComparingLong(Position::z);

  /// A row: the height of the block to hold, and how many above it stay clear.
  private record Held(long top, long clear) {}

  private BridgeFormation() {}

  static ByteBuffer of(BridgeDesign design, Lowered lowered) {
    var rows = new TreeMap<Position, Held>(ORDER);
    abutments(design, rows);
    footings(design, lowered, rows);

    var formation = Formation.builder();
    rows.forEach((column, held) ->
        formation.column(
            Math.toIntExact(column.x()),
            Math.toIntExact(column.z()),
            Math.toIntExact(held.top()),
            Math.toIntExact(held.clear())));
    var payload = new ByteArrayOutputStream();
    try {
      formation.writeTo(payload);
    } catch (IOException impossible) {
      throw new UncheckedIOException("Unable to encode the bridge's formation", impossible);
    }
    return ByteBuffer.wrap(payload.toByteArray());
  }

  private static void abutments(BridgeDesign design, Map<Position, Held> rows) {
    StructureLine line = design.line();
    SupportRows asked = design.asked();
    Supports.Walked walk = Supports.walked(line, design.problem()::lower, design.request().roles());
    for (int station : new int[] {line.first(), line.last()}) {
      long top = asked.soffit(station) - 1;
      long clear = line.stations().get(station).y() - top + HEADROOM;
      for (long across = asked.left(); across <= asked.right(); across++) {
        for (Position at : walk.stretch(across, station)) {
          rows.putIfAbsent(new Position(at.x(), 0, at.z()), new Held(top, clear));
        }
      }
    }
  }

  /// The columns that legs and footings stand in, at their highest rock or soil. A column of a
  /// carried deck is left to the element that the deck is of, which may hold it at its own height.
  private static void footings(BridgeDesign design, Lowered lowered, Map<Position, Held> rows) {
    Set<Position> hosted = new HashSet<>();
    design.carried().forEach(at -> hosted.add(new Position(at.x(), 0, at.z())));
    Map<Position, Long> under = design.asked().lowest();
    for (Map.Entry<Position, LoweredCell> cell : lowered.cells().entrySet()) {
      Position at = cell.getKey();
      var column = new Position(at.x(), 0, at.z());
      boolean support = cell.getValue().part().filter(BridgeCheck::supportColumn).isPresent();
      if (!support || rows.containsKey(column) || hosted.contains(column)) {
        continue;
      }
      // A footing reaches past the deck's columns, where the deck gives no height to start from.
      long from =
          under.getOrDefault(column, design.line().stations().get(design.line().first()).y());
      ground(design, column, from).ifPresent(height -> rows.put(column, new Held(height, 0)));
    }
  }

  private static OptionalLong ground(BridgeDesign design, Position column, long from) {
    long bottom = design.problem().bounds().min().y();
    for (long y = from; y >= bottom; y--) {
      var at = new Position(column.x(), y, column.z());
      NaturalGround.Kind kind =
          BridgeCheck.block(design, at)
              .map((BlockState state) -> design.ground().kindOf(state))
              .orElse(NaturalGround.Kind.NONE);
      if (kind == NaturalGround.Kind.ROCK || kind == NaturalGround.Kind.SOIL) {
        return OptionalLong.of(y);
      }
    }
    return OptionalLong.empty();
  }
}
