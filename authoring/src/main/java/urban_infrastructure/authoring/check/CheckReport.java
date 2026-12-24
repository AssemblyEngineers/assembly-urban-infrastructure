package urban_infrastructure.authoring.check;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// What the check found: the rows that ran and those that failed, both in the order of the table.
///
/// @param structure the name of the structure
/// @param ran the names of the rows that ran, which the solver lists in its summary
/// @param failures the rows that failed, none when the structure passes
public record CheckReport(Name structure, List<String> ran, List<CheckFailure> failures) {
  /// The most cells that a stop names.
  private static final int NAMED_CELLS = 16;

  /// Copies the lists.
  public CheckReport {
    ran = List.copyOf(ran);
    failures = List.copyOf(failures);
  }

  /// The outcome of a solve whose cells fail a row, which the solver returns in place of its
  /// solution. It names the first failed row with its sentence and its lowest cells, then every
  /// other failed row, and its one stop is at the box around the cells of the first.
  ///
  /// @return the stopped outcome, or empty when every row holds
  public Optional<Stopped> stopped() {
    if (failures.isEmpty()) {
      return Optional.empty();
    }
    CheckFailure first = failures.getFirst();
    var reason =
        new StringBuilder("The finished cells of ")
            .append(structure.text())
            .append(" fail the check ")
            .append(first.row())
            .append(". ")
            .append(first.sentence())
            .append(" Cells ")
            .append(named(first.cells()))
            .append('.');
    if (failures.size() > 1) {
      reason
          .append(" Also failed: ")
          .append(
              failures.stream().skip(1).map(CheckFailure::row).collect(Collectors.joining(", ")))
          .append('.');
    }
    String text = reason.toString();
    return Optional.of(new Stopped(text, List.of(new Stop(text, around(first.cells())))));
  }

  private static String named(List<Position> cells) {
    var named = new ArrayList<String>();
    for (Position at : cells.subList(0, Math.min(NAMED_CELLS, cells.size()))) {
      named.add("[" + at.x() + ", " + at.y() + ", " + at.z() + "]");
    }
    String text = String.join(", ", named);
    int more = cells.size() - named.size();
    return more == 0 ? text : text + " and " + more + " more";
  }

  private static Box around(List<Position> cells) {
    Position min = cells.getFirst();
    Position max = min;
    for (Position at : cells) {
      min =
          new Position(
              Math.min(min.x(), at.x()), Math.min(min.y(), at.y()), Math.min(min.z(), at.z()));
      max =
          new Position(
              Math.max(max.x(), at.x()), Math.max(max.y(), at.y()), Math.max(max.z(), at.z()));
    }
    return new Box(min, max);
  }
}
