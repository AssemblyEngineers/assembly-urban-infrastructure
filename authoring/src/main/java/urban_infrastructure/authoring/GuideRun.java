package urban_infrastructure.authoring;

/// One guide on one side along one stretch of line stations.
///
/// @param spec the record it comes from
/// @param sign the side it is on
/// @param written the offset of the column that `across` names, where no point moves it
/// @param from its first line station
/// @param to its last line station
/// @param heights its height at each station from `from`, counted from the sweep's path
/// @param shifts how far its points move it at each station from `from`, outward on a side and to
///   the right at the center
record GuideRun(
    TypeSpec.Guide spec, int sign, long written, int from, int to, long[] heights, long[] shifts) {
  boolean runsAt(int station) {
    return station >= from && station <= to;
  }

  long height(int station) {
    return heights[station - from];
  }

  long shift(int station) {
    return shifts[station - from];
  }

  /// The offset of the column that `across` names at a station.
  long across(int station) {
    return written + (sign < 0 ? -shift(station) : shift(station));
  }
}
