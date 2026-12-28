package urban_infrastructure.authoring;

import java.util.List;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;

/// A trial's path in its own coordinates.
final class TrialLine {
  private TrialLine() {}

  /// The straight line of a trial, with its points in the coordinates of the trial.
  static StructureLine of(Name name, List<Position> corners) {
    List<Long> radii = java.util.Collections.nCopies(corners.size(), 0L);
    LaidLine laid = LaidLine.of(corners, radii);
    return new StructureLine(
        corners,
        radii,
        laid.line(),
        laid.stations(),
        0,
        laid.stations().size() - 1,
        new StopSubject(name, new Name("path")));
  }
}
