package urban_infrastructure;

/// What became of one support, or of one leg of a support with a leg on each side. The review and
/// the plan's report read it, and nothing is built from it.
///
/// @see SolvedLine#supports()
public final class SolvedSupport {
  /// It stands where the type wants it.
  public static final int PLACED = 0;

  /// It stands at another station than the type wants.
  public static final int MOVED = 1;

  /// It was left out.
  public static final int SKIPPED = 2;

  /// It is under the line.
  public static final int CENTER = 0;

  /// It is to the left of the line.
  public static final int LEFT = 1;

  /// It is to the right of the line.
  public static final int RIGHT = 2;

  private final int entry;
  private final String part;
  private final int planned;
  private final int side;
  private final int outcome;
  private final String reason;
  private final int[] extent;

  private SolvedSupport(
      int entry, String part, int planned, int side, int outcome, String reason, int[] extent) {
    this.entry = entry;
    this.part = part;
    this.planned = planned;
    this.side = side;
    this.outcome = outcome;
    this.reason = reason;
    this.extent = extent;
  }

  /// A support that stands somewhere.
  ///
  /// @param entry its place among the `supports` of the type, from 0
  /// @param part the role its column is built of
  /// @param planned the station of the line that the type wants its middle at
  /// @param side [#CENTER], [#LEFT] or [#RIGHT]
  /// @param reason why it was moved from there, such as `no_bearing`, empty when it was not
  /// @param stations the first and the last station it covers
  /// @param across the columns it covers, from the leftmost to the rightmost
  /// @param heights the world heights of its lowest and its highest block, a footing and a cap
  ///   included
  /// @return the support
  public static SolvedSupport standing(
      int entry,
      String part,
      int planned,
      int side,
      String reason,
      int[] stations,
      int[] across,
      int[] heights) {
    var extent = new int[] {stations[0], stations[1], across[0], across[1], heights[0], heights[1]};
    int outcome = reason.length() == 0 ? PLACED : MOVED;
    return new SolvedSupport(entry, part, planned, side, outcome, reason, extent);
  }

  /// A support that was left out.
  ///
  /// @param entry its place among the `supports` of the type, from 0
  /// @param part the role its column would have been built of
  /// @param planned the station of the line that the type wants its middle at
  /// @param side [#CENTER], [#LEFT] or [#RIGHT]
  /// @param reason why it was left out, such as `over_road`
  /// @return the support
  public static SolvedSupport skipped(
      int entry, String part, int planned, int side, String reason) {
    return new SolvedSupport(entry, part, planned, side, SKIPPED, reason, new int[6]);
  }

  /// @return its place among the `supports` of the type, from 0
  public int entry() {
    return entry;
  }

  /// @return the role its column is built of
  public String part() {
    return part;
  }

  /// @return the station of the line that the type wants its middle at
  public int planned() {
    return planned;
  }

  /// @return [#CENTER], [#LEFT] or [#RIGHT]
  public int side() {
    return side;
  }

  /// @return [#PLACED], [#MOVED] or [#SKIPPED]
  public int outcome() {
    return outcome;
  }

  /// @return why it was moved or left out, empty when it is where the type wants it
  public String reason() {
    return reason;
  }

  /// @return the first station it covers. This and every value after it is 0 for one that was left
  ///   out
  public int firstStation() {
    return extent[0];
  }

  /// @return the last station it covers
  public int lastStation() {
    return extent[1];
  }

  /// @return the leftmost column it covers, counted to the right of the line
  public int left() {
    return extent[2];
  }

  /// @return the rightmost column it covers
  public int right() {
    return extent[3];
  }

  /// @return the world height of its lowest block
  public int base() {
    return extent[4];
  }

  /// @return the world height of its highest block
  public int top() {
    return extent[5];
  }
}
