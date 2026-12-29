package urban_infrastructure.studio;

import org.jspecify.annotations.Nullable;

/// What was read of a structure's last solve.
///
/// @param element the structure's element
/// @param drawing what the solve drew, or null for a kind that draws nothing
/// @param records its kit, its line and its supports
record SolvedFacts(String element, @Nullable Drawing drawing, SolvedRecords records) {
  /// The facts of a solve, with its marks told as its records have their supports.
  static SolvedFacts of(String element, @Nullable Drawing drawing, SolvedRecords records) {
    Drawing told =
        drawing == null
            ? null
            : records.line().map(line -> SupportStates.told(drawing, line)).orElse(drawing);
    return new SolvedFacts(element, told, records);
  }
}
