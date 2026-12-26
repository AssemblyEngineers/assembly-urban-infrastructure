package urban_infrastructure.words;

/// The station that stands for a support, the middle one that a sentence names, and the way back.
/// The solver places supports by the first, and Studio reads by the second where one stands, so the
/// two are kept together. Stations count from 0 at the start of the structure, and `length` is the
/// number of its last one.
public final class SupportStations {
  private SupportStations() {}

  /// The middle station of a support: of two, the one nearer the middle of the structure, else the
  /// earlier.
  ///
  /// @param from its first station
  /// @param thick how many stations it covers
  public static int middle(int from, int thick, int length) {
    int low = from + (thick - 1) / 2;
    if (thick % 2 == 1) {
      return low;
    }
    return Math.abs(2 * (low + 1) - length) < Math.abs(2 * low - length) ? low + 1 : low;
  }

  /// The first station of a support with this middle. Two can have the same one, and only for a
  /// support at the middle of the structure, so the one that the solver takes there is taken first.
  /// With `spacing = fixed` the solver can want the other one, which a solved file does not tell
  /// apart.
  ///
  /// @param middle a station that [#middle] gives for some first station
  /// @param thick how many stations it covers
  public static int first(int middle, int thick, int length) {
    // The first station of a support that the solver wants at half the length.
    int centered = (length + 1 - thick) / 2;
    if (middle(centered, thick, length) == middle) {
      return centered;
    }
    int earlier = middle - thick / 2;
    return middle(earlier, thick, length) == middle ? earlier : earlier + 1;
  }
}
