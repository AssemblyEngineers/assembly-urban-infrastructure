package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.assemblyengine.extension.api.space.BlockState;
import org.jspecify.annotations.Nullable;

/// The legs that are alike and stand in the same columns, or in mirrored ones, at several places of
/// the line: what one record of a type's supports says, before its places are read as a spacing or
/// as fractions.
///
/// @param columns the columns of one leg as an offset to the right of the line, of the left one
///   where there is a leg on each side
/// @param both whether it has a mirrored leg on the other side
/// @param legs the legs, those of the left side where both have them, in the order of the line
record Support(int columns, boolean both, List<Leg> legs) {
  /// What two legs have in common when one record stands for both.
  private record Kind(
      int o,
      int wide,
      int thick,
      int top,
      BlockState block,
      Leg.@Nullable Lower lower,
      Leg.@Nullable Cap cap,
      Leg.@Nullable Footing footing) {
    static Kind of(Leg leg) {
      return new Kind(
          leg.o(),
          leg.wide(),
          leg.thick(),
          leg.top(),
          leg.block(),
          leg.lower(),
          leg.cap(),
          leg.footing());
    }

    Kind mirrored(Deck deck) {
      return new Kind(
          deck.left() + deck.right() - o - wide + 1, wide, thick, top, block, lower, cap, footing);
    }
  }

  Leg first() {
    return legs.getFirst();
  }

  /// The stations at which its legs stand.
  List<Integer> stations() {
    var stations = new ArrayList<Integer>();
    for (Leg leg : legs) {
      for (int station = leg.first(); station <= leg.last(); station++) {
        stations.add(station);
      }
    }
    return stations;
  }

  static List<Support> of(List<Leg> legs, Deck deck) {
    var kinds = new LinkedHashMap<Kind, List<Leg>>();
    legs.forEach(leg -> kinds.computeIfAbsent(Kind.of(leg), kind -> new ArrayList<>()).add(leg));
    var supports = new ArrayList<Support>();
    var taken = new java.util.HashSet<Kind>();
    kinds.forEach((kind, held) -> {
      if (!taken.add(kind)) {
        return;
      }
      Kind other = kind.mirrored(deck);
      List<Leg> across = kinds.get(other);
      boolean both =
          !other.equals(kind) && across != null && stationsOf(across).equals(stationsOf(held));
      if (both) {
        taken.add(other);
        Kind left = kind.o() < other.o() ? kind : other;
        supports.add(new Support(left.o(), true, List.copyOf(kinds.get(left))));
      } else {
        supports.add(new Support(kind.o(), false, List.copyOf(held)));
      }
    });
    return supports;
  }

  private static List<Integer> stationsOf(List<Leg> legs) {
    return legs.stream().map(Leg::first).toList();
  }
}
