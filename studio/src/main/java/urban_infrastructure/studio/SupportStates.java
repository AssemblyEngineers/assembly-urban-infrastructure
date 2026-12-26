package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import urban_infrastructure.words.ReasonWords;
import urban_infrastructure.words.SupportWords;

/// Reads the legs and the cap of each support together, and gives each of its marks what the review
/// of the solve says of it.
///
/// A leg that the ground takes is saved as left out, though its support may stand on its cap. The
/// line has that cap, which is how such a support is known here, and where it stands. Its marks are
/// then given as of a support that stands there. The file does not say why a support on its cap was
/// moved.
final class SupportStates {
  private static final String IN_THE_GROUND = "on_ground";

  private SupportStates() {}

  /// The records of one support.
  private record Support(int entry, int planned, List<SolvedRecords.Support> legs) {
    /// Whether the ground takes every leg.
    boolean buried() {
      return legs.stream()
          .allMatch(
              leg -> leg.outcome() == SolvedRecords.LEFT_OUT && leg.reason().equals(IN_THE_GROUND));
    }
  }

  static Drawing told(Drawing drawing, SolvedRecords.Line line) {
    List<Support> supports = supports(line);
    Map<Support, SolvedRecords.Cap> caps = caps(supports, line.caps());
    var marks = new ArrayList<>(drawing.marks());
    var taken = new boolean[marks.size()];
    for (Support support : supports) {
      var cap = caps.get(support);
      int station = cap == null ? support.planned() : station(line, support, cap);
      // The mark of each leg, or -1, and where the drawing says that a moved one stands.
      var own = new int[support.legs().size()];
      for (int i = 0; i < own.length; i++) {
        SolvedRecords.Support leg = support.legs().get(i);
        own[i] = find(drawing.marks(), leg, taken);
        if (own[i] < 0) continue;
        taken[own[i]] = true;
        if (leg.outcome() == Drawing.Mark.MOVED) station = drawing.marks().get(own[i]).station();
      }

      boolean capped = line.caps().stream().anyMatch(found -> found.entry() == support.entry());
      List<SupportWords.Told> told = tell(support, station, cap != null, capped);
      for (int i = 0; i < own.length; i++) {
        if (own[i] < 0) continue;
        int side = support.legs().get(i).side();
        String sentence =
            told.stream()
                .filter(said -> said.side() == 0 || said.side() == side)
                .map(SupportWords.Told::sentence)
                .findFirst()
                .orElse("");
        Drawing.Mark mark = drawing.marks().get(own[i]);
        marks.set(
            own[i],
            cap == null ? with(mark, sentence) : standing(drawing, mark, station, sentence));
      }
    }
    return new Drawing(
        drawing.first(),
        drawing.stations(),
        drawing.tracks(),
        marks,
        drawing.bands(),
        drawing.faces());
  }

  private static List<Support> supports(SolvedRecords.Line line) {
    var found = new LinkedHashMap<String, Support>();
    for (SolvedRecords.Support leg : line.supports()) {
      found
          .computeIfAbsent(
              leg.entry() + ":" + leg.station(),
              _ -> new Support(leg.entry(), leg.station(), new ArrayList<>()))
          .legs()
          .add(leg);
    }
    return List.copyOf(found.values());
  }

  /// The cap of each support that stands on it: of the stretches of its entry's cap that no
  /// standing leg is under, the one nearest to where it was wanted.
  private static Map<Support, SolvedRecords.Cap> caps(
      List<Support> supports, List<SolvedRecords.Cap> caps) {
    record Pair(Support support, SolvedRecords.Cap cap) {
      int apart() {
        return Math.abs(cap.first() + cap.last() - 2 * support.planned());
      }
    }
    var pairs = new ArrayList<Pair>();
    for (SolvedRecords.Cap cap : free(supports, caps)) {
      for (Support support : supports) {
        if (support.entry() == cap.entry() && support.buried()) pairs.add(new Pair(support, cap));
      }
    }
    pairs.sort(Comparator.comparingInt(Pair::apart));

    var found = new HashMap<Support, SolvedRecords.Cap>();
    for (Pair pair : pairs) {
      if (!found.containsValue(pair.cap())) found.putIfAbsent(pair.support(), pair.cap());
    }
    return found;
  }

  /// The stretches of cap that no standing leg of their entry is under.
  private static List<SolvedRecords.Cap> free(
      List<Support> supports, List<SolvedRecords.Cap> caps) {
    List<SolvedRecords.Cap> free = caps;
    for (Support support : supports) {
      for (SolvedRecords.Support leg : support.legs()) {
        if (leg.covers() > 0) free = without(free, leg);
      }
    }
    return free;
  }

  private static List<SolvedRecords.Cap> without(
      List<SolvedRecords.Cap> caps, SolvedRecords.Support leg) {
    int last = leg.from() + leg.covers() - 1;
    var left = new ArrayList<SolvedRecords.Cap>();
    for (SolvedRecords.Cap cap : caps) {
      if (cap.entry() != leg.entry() || cap.last() < leg.from() || cap.first() > last) {
        left.add(cap);
        continue;
      }
      if (cap.first() < leg.from()) {
        left.add(new SolvedRecords.Cap(cap.entry(), cap.first(), leg.from() - 1));
      }
      if (cap.last() > last) {
        left.add(new SolvedRecords.Cap(cap.entry(), last + 1, cap.last()));
      }
    }
    return left;
  }

  /// Where a support stands on its cap, as the review names it: where it was wanted, and as far
  /// from there as its first station moved. The ground may take a whole station of a cap, so a
  /// support has moved only when its cap reaches past where it would have stood.
  private static int station(SolvedRecords.Line line, Support support, SolvedRecords.Cap cap) {
    // As many stations as a support of the same entry stands on, or else as the cap covers.
    int thick =
        line.supports().stream()
            .filter(leg -> leg.entry() == support.entry())
            .mapToInt(SolvedRecords.Support::covers)
            .max()
            .orElse(0);
    thick = Math.max(thick, cap.last() - cap.first() + 1);

    // The first station of a support whose middle is where it was wanted. That of one an even
    // number long is the station of its two middle ones that is nearer to the middle of the line.
    int length = line.last() - line.first();
    int planned = support.planned() - line.first();
    int low = planned;
    if (thick % 2 == 0 && Math.abs(2 * planned - length) < Math.abs(2 * planned - 2 - length)) {
      low--;
    }
    int from = line.first() + low - (thick - 1) / 2;
    int before = Math.min(0, cap.first() - from);
    int after = Math.max(0, cap.last() - (from + thick - 1));
    return support.planned() + before + after;
  }

  /// @param station where it stands, the planned station when it did not move
  /// @param capped whether the supports of the entry have a cap
  private static List<SupportWords.Told> tell(
      Support support, int station, boolean onCap, boolean capped) {
    List<SupportWords.Leg> legs = new ArrayList<>();
    for (SolvedRecords.Support leg : support.legs()) {
      SupportWords.Fate fate =
          switch (leg.outcome()) {
            case SolvedRecords.STANDS -> SupportWords.Fate.STANDS;
            case SolvedRecords.LEFT_OUT ->
                leg.reason().equals(IN_THE_GROUND)
                    ? SupportWords.Fate.TAKEN
                    : SupportWords.Fate.LEFT_OUT;
            default -> SupportWords.Fate.MOVED;
          };
      String why =
          leg.reason().equals(IN_THE_GROUND)
              ? ReasonWords.onGround(capped)
              : ReasonWords.support(leg.reason());
      legs.add(new SupportWords.Leg(leg.side(), fate, why));
    }
    return SupportWords.tell(new SupportWords.Support(support.planned(), station, legs, onCap, ""));
  }

  private static int find(List<Drawing.Mark> marks, SolvedRecords.Support leg, boolean[] taken) {
    for (int i = 0; i < marks.size(); i++) {
      Drawing.Mark mark = marks.get(i);
      if (!taken[i]
          && mark.planned() == leg.station()
          && mark.side() == leg.side()
          && mark.outcome() == leg.outcome()
          && mark.reason().equals(leg.reason())) {
        return i;
      }
    }
    return -1;
  }

  private static Drawing.Mark with(Drawing.Mark mark, String told) {
    return new Drawing.Mark(
        mark.station(),
        mark.planned(),
        mark.x(),
        mark.z(),
        mark.side(),
        mark.outcome(),
        mark.reason(),
        mark.lowest(),
        mark.highest(),
        told);
  }

  /// The mark of a leg of a support that stands on its cap: at the cap's station, between the
  /// ground and the deck, as far to its side of the line as the drawing has it.
  private static Drawing.Mark standing(
      Drawing drawing, Drawing.Mark mark, int station, String told) {
    int x = mark.x();
    int z = mark.z();
    if (station >= drawing.first() && station <= drawing.last()) {
      x += drawing.column(station).x() - drawing.column(mark.planned()).x();
      z += drawing.column(station).z() - drawing.column(mark.planned()).z();
    }
    var there =
        new Drawing.Mark(
            station, mark.planned(), x, z, mark.side(), Drawing.Mark.SKIPPED, mark.reason(), 0, 0);
    int outcome = station == mark.planned() ? SolvedRecords.STANDS : Drawing.Mark.MOVED;
    return new Drawing.Mark(
        station,
        mark.planned(),
        x,
        z,
        mark.side(),
        outcome,
        mark.reason(),
        StructureLayers.bottom(drawing, there),
        StructureLayers.top(drawing, there) - 1,
        told);
  }
}
