package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;

/// The ground fixtures ask of an earthwork that fits them: a claim on every cell of a part or a
/// run, so that it is surveyed as it was before them, and a row that holds the ground each part
/// stands on. A part on a built block has no row, whether the block is the host's or another's,
/// since what owns the block holds the ground under it.
///
/// A row asks for no clear space, which the claims give the part's own cells. It pins the whole
/// column at the foot, so there is none where the earthwork would have to dig to get there: where
/// natural ground stands over the foot in a cell that no part takes, and where a part is dug into
/// its column and the ground beside it stands higher than the foot.
final class FixtureFormation {
  /// The steps to the four columns that share a side with a column.
  private static final List<Position> SIDES =
      List.of(
          new Position(-1, 0, 0),
          new Position(1, 0, 0),
          new Position(0, 0, -1),
          new Position(0, 0, 1));

  private FixtureFormation() {}

  /// @param record the record that has been told every cell of this solve
  /// @param ceiling the height of the site's highest cells
  static ByteBuffer of(
      FixtureSolver.Layout layout, FixtureWorld world, StructureRecord record, long ceiling) {
    var rows = new TreeMap<Position, Long>(FixtureChanges.ORDER);
    for (FixturePlacement.Place place : layout.places()) {
      var cells = place.cells().keySet();
      long foot = cells.stream().mapToLong(Position::y).min().orElse(0);
      for (Position at : cells) {
        var under = new Position(at.x(), at.y() - 1, at.z());
        if (at.y() == foot
            && world.holds(under) == FixtureWorld.Holds.GROUND
            && !digs(world, layout.set().keySet(), under, ceiling)) {
          rows.put(new Position(at.x(), 0, at.z()), under.y());
        }
      }
    }

    var formation = Formation.builder();
    rows.forEach((column, top) ->
        formation.column(
            Math.toIntExact(column.x()), Math.toIntExact(column.z()), Math.toIntExact(top), 0));
    record.claim(formation);
    var payload = new ByteArrayOutputStream();
    try {
      formation.writeTo(payload);
    } catch (IOException impossible) {
      throw new UncheckedIOException("Unable to encode the fixtures' formation", impossible);
    }
    return ByteBuffer.wrap(payload.toByteArray());
  }

  /// Whether an earthwork would dig to hold a support.
  private static boolean digs(FixtureWorld world, Set<Position> set, Position under, long ceiling) {
    boolean dugIn = false;
    for (long y = under.y() + 1; y <= ceiling; y++) {
      var at = new Position(under.x(), y, under.z());
      if (world.holds(at) == FixtureWorld.Holds.GROUND) {
        if (!set.contains(at)) {
          return true;
        }
        dugIn = true;
      }
    }
    return dugIn
        && SIDES.stream()
            .map(step -> new Position(under.x() + step.x(), under.y() + 1, under.z() + step.z()))
            .anyMatch(beside -> world.holds(beside) == FixtureWorld.Holds.GROUND);
  }
}
