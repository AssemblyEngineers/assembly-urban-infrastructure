package urban_infrastructure.authoring;

/// One leg of a support that has cells, as braces and slots see it.
///
/// @param place where it stands
/// @param sign the side it is on
/// @param column the offset that `across` names: its outermost column at a side
/// @param top the height of the highest cell of its column
record Leg(Placement place, int sign, long column, long top) {
  boolean runsAt(int structureStation) {
    return structureStation >= place.from() && structureStation <= place.to();
  }
}
