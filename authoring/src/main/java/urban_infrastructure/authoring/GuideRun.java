package urban_infrastructure.authoring;

/// One guide on one side along one stretch of line stations.
///
/// @param spec the record it comes from
/// @param sign the side it is on
/// @param across the offset of the column that `across` names
/// @param from its first line station
/// @param to its last line station
/// @param heights its height at each station from `from`, counted from the sweep's path
record GuideRun(TypeSpec.Guide spec, int sign, long across, int from, int to, long[] heights) {
  boolean runsAt(int station) {
    return station >= from && station <= to;
  }

  long height(int station) {
    return heights[station - from];
  }
}
