package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Optional;
import urban_infrastructure.authoring.Places;

/// Where one record of a type's sections draws: the stretch of the guide it follows and, along the
/// whole structure, its spacing.
///
/// @param from the first station of the guide
/// @param to the last station of the guide, after `from`, since a guide has a length
/// @param every the spacing of the record, or 0 to draw at every station of the guide
/// @param thick how many stations each place of a spacing covers
record SectionPlaces(int from, int to, int every, int thick) {
  /// The records that together draw at the stations of the legs and at no other station of a line:
  /// one record where a single spacing names them all, and otherwise one for each leg. Empty where
  /// no record draws at just a leg's own stations.
  ///
  /// @param length the number of the line's last station
  static List<SectionPlaces> of(int length, List<Leg> legs) {
    var wanted = new BitSet();
    legs.forEach(leg -> wanted.set(leg.first(), leg.last() + 1));
    if (legs.size() > 1) {
      int thick = legs.getFirst().last() - legs.getFirst().first() + 1;
      Optional<SectionPlaces> one =
          spaced(length, wanted.nextSetBit(0), wanted.length() - 1, thick, wanted);
      if (one.isPresent()) {
        return List.of(one.get());
      }
    }
    var each = new ArrayList<SectionPlaces>();
    for (Leg leg : legs) {
      Optional<SectionPlaces> one = one(length, leg.first(), leg.last());
      if (one.isEmpty()) {
        return List.of();
      }
      each.add(one.get());
    }
    return each;
  }

  /// A guide over the stations of one leg. A leg of one station takes a guide over it and the one
  /// beside it, with a spacing that draws at its own only.
  private static Optional<SectionPlaces> one(int length, int first, int last) {
    if (first < last) {
      return Optional.of(new SectionPlaces(first, last, 0, 1));
    }
    var wanted = new BitSet();
    wanted.set(first);
    Optional<SectionPlaces> after =
        first < length ? spaced(length, first, first + 1, 1, wanted) : Optional.empty();
    return after.isPresent() || first == 0 ? after : spaced(length, first - 1, first, 1, wanted);
  }

  /// The record over a stretch with the first spacing that draws at just the wanted stations.
  private static Optional<SectionPlaces> spaced(
      int length, int from, int to, int thick, BitSet wanted) {
    if (from >= to) {
      return Optional.empty();
    }
    for (int every = 2; every <= length + 1; every++) {
      var drawn = new BitSet();
      for (long place : Places.even(length, every, thick)) {
        drawn.set((int) place, (int) place + thick);
      }
      drawn.clear(0, from);
      drawn.clear(to + 1, Math.max(to + 1, drawn.length()));
      if (drawn.equals(wanted)) {
        return Optional.of(new SectionPlaces(from, to, every, thick));
      }
    }
    return Optional.empty();
  }
}
