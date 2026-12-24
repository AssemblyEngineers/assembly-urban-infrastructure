package urban_infrastructure.authoring.check;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.Position;

/// Runs the table of rows over the finished cells of a structure. A solver calls it on every solve,
/// after `Problem.lower`, and writes its solved file only when no row fails:
///
/// ```java
/// CheckReport report = StructureCheck.run(request);
/// Optional<Stopped> failed = report.stopped();
/// if (failed.isPresent()) {
///   return failed.get();
/// }
/// ```
///
/// Its time grows in proportion to the number of cells, apart from sorting what fails.
public final class StructureCheck {
  private StructureCheck() {}

  /// Runs every row that applies to the request's kind, each whether or not an earlier one failed.
  public static CheckReport run(CheckRequest request) {
    var cells = new CheckCells(request);
    var ran = new ArrayList<String>();
    var failures = new ArrayList<CheckFailure>();
    for (CheckRow row : CheckRows.TABLE) {
      if (!row.kinds().contains(request.kind())) {
        continue;
      }
      ran.add(row.name());
      List<Position> failing = List.copyOf(new TreeSet<>(row.failing().apply(cells)));
      if (!failing.isEmpty()) {
        failures.add(new CheckFailure(row.name(), row.sentence(), failing));
      }
    }
    return new CheckReport(request.keepOut().structure(), ran, failures);
  }
}
