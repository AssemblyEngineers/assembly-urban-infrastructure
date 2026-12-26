package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Name;

/// The settings of the site that the solve of a structure reads.
final class StructureSettings {
  /// The least and the most that a clear height of the site may be.
  private static final long LEAST_CLEAR = 0;

  private static final long MOST_CLEAR = 64;

  private StructureSettings() {}

  private static final Name GROUP = new Name("urban_infrastructure");

  /// A clear height of the site. The Engine takes the declared range as a hint only.
  static long clearance(Problem problem, String setting) {
    return held(problem, setting, problem.element().setting(new Name(setting)).integerOrDefault());
  }

  /// The same for a solver of any kind, whose own element has the settings of another component.
  static long clearanceFromAnywhere(Problem problem, String setting) {
    return held(problem, setting, problem.setting(GROUP, new Name(setting)).integerOrDefault());
  }

  private static long held(Problem problem, String setting, long blocks) {
    if (blocks < LEAST_CLEAR || blocks > MOST_CLEAR) {
      String reason =
          "The setting "
              + setting
              + " is "
              + blocks
              + ". Set it from "
              + LEAST_CLEAR
              + " to "
              + MOST_CLEAR
              + " in settings urban_infrastructure.";
      throw new Refusal(reason, problem.bounds());
    }
    return blocks;
  }
}
