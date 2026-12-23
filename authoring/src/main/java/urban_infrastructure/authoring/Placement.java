package urban_infrastructure.authoring;

/// Where one support of a type stands, in structure stations.
///
/// @param entry the place of its record in the type
/// @param planned the station the type wants its middle at
/// @param from its first station
/// @param thick how many stations it covers
/// @param reason why the ground moved it or left it out, empty when neither
/// @param leftOut whether the ground left it out
record Placement(int entry, int planned, int from, int thick, String reason, boolean leftOut) {
  int to() {
    return from + thick - 1;
  }
}
