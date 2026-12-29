package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.authoring.Places;
import urban_infrastructure.words.SupportStations;

/// The records of a type's supports and what it says of its abutments.
///
/// Supports whose middles stand at the same stations are written with the same places, so that the
/// legs of a bent stay together on a line of any length.
final class TypeSupports {
  /// One record for each leg, at its fraction of the length.
  private static final Spacing EACH = new Spacing(0, false);

  private final Deck deck;
  private final int length;
  private final Guides guides;
  private final List<Member> members;
  private final List<Support> supports;
  private final Roles roles;
  private final List<String> notes;

  /// Whether every support is placed by fraction, as under an arch.
  private final boolean fractions;

  private final List<Written> written = new ArrayList<>();

  /// A record, with the height of the legs that it stands for, their part and what they stand on.
  ///
  /// @param lower whether it is the lower part of legs that another record draws whole
  private record Written(int top, String part, boolean rock, boolean lower, String text) {}

  /// How the supports of one list of stations are laid out.
  ///
  /// @param every the spacing of their records, or 0 for a record at each leg
  /// @param fixed whether it is a fixed one
  private record Spacing(int every, boolean fixed) {}

  /// The spacing of the supports whose middles stand at each list of stations.
  private final java.util.Map<List<Integer>, Spacing> spacings = new java.util.HashMap<>();

  /// The fields of a fixed spacing, for each support that is written with one.
  private final java.util.Map<Support, String> fixedFields = new java.util.HashMap<>();

  /// The names of each support's records, for the braces on it.
  private final List<List<String>> names = new ArrayList<>();

  /// Whether each support stands on the center line, rather than on one side or both.
  private final List<Boolean> centered = new ArrayList<>();

  private final java.util.Map<String, String> taken = new java.util.LinkedHashMap<>();

  /// The legs of each support that one spacing draws, at the places of that spacing.
  private final java.util.Map<Support, List<Leg>> spaced = new java.util.LinkedHashMap<>();

  /// Whether a fixed spacing may stand supports past the last one found.
  private final boolean mayGoOn;

  /// Whether one does.
  private boolean goesOn;

  TypeSupports(Shape shape, Guides guides, Roles roles, List<String> notes, boolean mayGoOn) {
    this.mayGoOn = mayGoOn;
    this.deck = shape.deck();
    this.length = shape.length();
    this.members = shape.members();
    this.supports = shape.supports();
    this.guides = guides;
    this.roles = roles;
    this.notes = notes;
    this.fractions =
        java.util.stream.IntStream.range(0, members.size())
            .anyMatch(i -> guides.member(i).startsWith("rib"));
  }

  /// Whether a fixed spacing stands a support past the last one that was found.
  boolean goesOn() {
    return goesOn;
  }

  List<String> records() {
    return ordered().map(Written::text).toList();
  }

  /// The records, those of the highest supports first: where two stand against each other a bridge
  /// draws the one written first, and the shaft of a tower goes through the footing beside it.
  private Stream<Written> ordered() {
    return written.stream().sorted(Comparator.comparingInt(Written::top).reversed());
  }

  /// The legs of a support where its records draw them: those of a spacing stand at its places,
  /// which are not their found stations where no spacing has those.
  List<Leg> drawn(Support support) {
    return spaced.getOrDefault(support, support.legs());
  }

  /// The fields that say the places of a support's records, where they are of a fixed spacing.
  Optional<String> fixedSpacing(Support support) {
    return Optional.ofNullable(fixedFields.get(support));
  }

  /// The names of the records of a support.
  List<String> names(int support) {
    return names.get(support);
  }

  boolean centered(int support) {
    return centered.get(support);
  }

  /// Writes the records of a support.
  void add(Support support) {
    Leg leg = support.first();
    centered.add(!support.both() && leg.o() <= deck.right() && leg.to() >= deck.left());
    String word = word(support, held(leg));
    String role = roles.of(word, leg.block());
    String foot = leg.lower() == null ? null : roles.of("base", leg.lower().block());
    var own = new ArrayList<String>();
    for (Place place : places(support)) {
      Leg at = place.leg();
      // The lower part comes first, since a bridge draws the first of two that share their cells.
      if (foot != null) {
        var fields = new ArrayList<String>(shape(support, at));
        // Every leg of a support has the lower part that its first has.
        fields.add("rise = " + requireNonNull(at.lower()).top());
        footing(fields, at.footing());
        bearing(fields, at);
        String name = Roles.named(taken, word + "_base", "record " + taken.size());
        written.add(
            new Written(at.top(), foot, at.rock(), true, record(name, foot, place, fields)));
      }
      String name = Roles.named(taken, word, "record " + taken.size());
      own.add(name);
      written.add(
          new Written(
              at.top(), role, leg.rock(), false, record(name, role, place, fields(support, at))));
    }
    names.add(own);
  }

  private static String record(String name, String part, Place place, List<String> fields) {
    return "{ name = "
        + name
        + " part = "
        + part
        + " "
        + place.written()
        + (fields.isEmpty() ? "" : " " + String.join(" ", fields))
        + " }";
  }

  /// The fields of a record besides its name, part and place. The member that a leg holds is looked
  /// up at the leg itself, since the legs at two places of one line can hold different ones.
  private List<String> fields(Support support, Leg leg) {
    var fields = new ArrayList<String>(shape(support, leg));
    // A support with a cap stands up to it under the deck, so it says neither to nor a rise.
    if (leg.cap() == null) {
      top(fields, leg);
    }
    cap(fields, leg.cap());
    // The footing of a leg of two blocks is written with its lower part.
    if (leg.lower() == null) {
      footing(fields, leg.footing());
    }
    bearing(fields, leg);
    return fields;
  }

  private static void bearing(List<String> fields, Leg leg) {
    if (!leg.rock()) {
      fields.add("bearing = ground");
    }
  }

  private int middle(Leg leg) {
    return SupportStations.middle(leg.first(), leg.thick(), length);
  }

  private String word(Support support, int to) {
    Leg leg = support.first();
    boolean rises = leg.top() > 0;
    boolean ends =
        support.legs().stream().allMatch(held -> held.first() <= 2 || held.last() >= length - 2);
    if (ends) {
      if (to >= 0 && guides.member(to).startsWith("rib")) {
        return "springing";
      }
      return rises && leg.thick() >= 4 ? "anchorage" : "bearing";
    }
    if (rises) {
      return "tower";
    }
    return support.both() ? "leg" : "pier";
  }

  private List<String> shape(Support support, Leg leg) {
    var fields = new ArrayList<String>();
    if (leg.thick() != 2) {
      fields.add("long = " + leg.thick());
    }
    if (leg.wide() != 2) {
      fields.add("wide = " + leg.wide());
    }
    if (support.both()) {
      fields.add("side = both");
      across(fields, deck.left() - leg.o());
    } else if (leg.o() > deck.right() || leg.to() < deck.left()) {
      boolean left = leg.to() < deck.left();
      fields.add(left ? "side = left" : "side = right");
      across(fields, left ? deck.left() - leg.o() : leg.to() - deck.right());
    } else {
      across(fields, leg.o() + (leg.wide() - 1) / 2);
    }
    return fields;
  }

  private static void across(List<String> fields, int across) {
    if (across != 0) {
      fields.add("across = " + across);
    }
  }

  /// The member that a support holds, or -1: the one whose lowest cell is directly over it, else
  /// the highest one below its top where it rises past the deck.
  private int held(Leg leg) {
    int middle = middle(leg);
    int best = -1;
    for (int i = 0; i < members.size(); i++) {
      Member member = members.get(i);
      if (member.to() < leg.o() - 1 || member.o() > leg.to() + 1 || !member.runsAt(middle)) {
        continue;
      }
      if (leg.top() == member.topAt(middle) - member.deep()) {
        return i;
      }
      if (leg.top() > 0
          && member.topAt(middle) < leg.top()
          && (best < 0 || member.topAt(middle) > members.get(best).topAt(middle))) {
        best = i;
      }
    }
    return best;
  }

  private void top(List<String> fields, Leg leg) {
    int middle = middle(leg);
    int to = held(leg);
    int under = deck.soffit() - 1 - (leg.cap() == null ? 0 : leg.cap().deep());
    if (leg.top() == under) {
      return;
    }
    if (to >= 0) {
      Member member = members.get(to);
      fields.add("to = " + guides.member(to));
      if (leg.top() != member.topAt(middle) - member.deep()) {
        fields.add("rise = " + (leg.top() - member.topAt(middle)));
      }
    } else if (leg.top() != 0) {
      fields.add("rise = " + leg.top());
    } else {
      notes.add("A support ends level with the deck's surface, which a type cannot say.");
    }
  }

  private void cap(List<String> fields, Leg.@Nullable Cap cap) {
    if (cap == null) {
      return;
    }
    fields.add("cap = " + roles.of("cap", cap.block()));
    if (cap.deep() != 1) {
      fields.add("cap_deep = " + cap.deep());
    }
    if (cap.out() != 0) {
      fields.add("cap_out = " + cap.out());
    }
  }

  private void footing(List<String> fields, Leg.@Nullable Footing footing) {
    if (footing == null) {
      return;
    }
    fields.add("footing = " + roles.of("footing", footing.block()));
    if (footing.out() != 1) {
      fields.add("footing_out = " + footing.out());
    }
    if (footing.deep() != 1) {
      fields.add("footing_deep = " + footing.deep());
    }
  }

  /// Where one record stands, and the leg that it is read from.
  private record Place(String written, Leg leg) {}

  /// Where a support's records stand: one record that repeats, as the supports of its stations are
  /// spaced, else one at each leg's fraction of the length.
  private List<Place> places(Support support) {
    int thick = support.first().thick();
    Spacing spacing = spacings.computeIfAbsent(middles(support), this::spacing);
    if (spacing.fixed()) {
      String written =
          "every = " + spacing.every() + " spacing = fixed start = " + middleOf(support.first());
      fixedFields.put(support, written);
      return List.of(new Place(written, support.first()));
    }
    if (spacing.every() > 0) {
      spaced.put(
          support,
          inner(support, spacing.every()).stream().map(at -> support.first().at(at)).toList());
      return List.of(new Place("every = " + spacing.every(), support.first()));
    }
    return support.legs().stream()
        .map(leg -> new Place("at = " + fraction(leg.first(), thick).written(), leg))
        .toList();
  }

  private Fraction fraction(int start, int thick) {
    if (start <= 0) {
      return Fraction.NONE;
    }
    return start + thick > length
        ? new Fraction(1, 1)
        : new Fraction(2L * start + thick - 1, 2L * length);
  }

  /// The station of the middle of a leg as `start` counts it, of an even length the earlier one.
  private static int middleOf(Leg leg) {
    return leg.first() + (leg.thick() - 1) / 2;
  }

  private static List<Integer> middles(Support support) {
    return support.legs().stream().map(TypeSupports::middleOf).toList();
  }

  /// How all the supports whose middles stand at these stations are laid out, with what the summary
  /// says of them. Three legs or more that stand within the line are repeated: at an even spacing
  /// that stands them there, else at a fixed one where they are one distance apart, else at an even
  /// spacing that moves them a little.
  private Spacing spacing(List<Integer> middles) {
    var group = supports.stream().filter(support -> middles(support).equals(middles)).toList();
    boolean inside =
        group.stream()
            .allMatch(
                support -> support.first().first() > 0 && support.legs().getLast().last() < length);
    if (fractions || middles.size() < 3 || !inside) {
      return EACH;
    }
    int even = evenly(group);
    if (even > 0) {
      return new Spacing(even, false);
    }
    int every = middles.get(1) - middles.get(0);
    for (int i = 2; i < middles.size(); i++) {
      if (middles.get(i) - middles.get(i - 1) != every) {
        return nearly(group, middles);
      }
    }
    return fixed(group, middles, every);
  }

  /// One fixed spacing for supports that stand one distance apart. Past the last one found it goes
  /// on to the end of the line, where a longer leg may have no room for a place that a shorter one
  /// has: the two would then not stay together, and each leg is written by itself.
  private Spacing fixed(List<Support> group, List<Integer> middles, int every) {
    var more = group.stream().map(support -> further(support, every)).distinct().toList();
    if (more.size() > 1) {
      return EACH;
    }
    String goingOn = "";
    if (!more.getFirst().isEmpty()) {
      if (!mayGoOn) {
        return nearly(group, middles);
      }
      goesOn = true;
      Set<Integer> at = more.getFirst();
      goingOn =
          " It goes on to the end of the line, so on this one it also stands supports at "
              + (at.size() == 1 ? "station " + at.iterator().next() : "stations " + at)
              + ", where none was found.";
    }
    notes.add(
        "The supports stand "
            + every
            + " blocks apart, the first at station "
            + middles.getFirst()
            + ", which no even spacing does. They are written with spacing = fixed, so a new"
            + " bridge counts those stations from the start of its path."
            + goingOn);
    return new Spacing(every, true);
  }

  /// The first station of each support of an even spacing but the two at the ends.
  private List<Integer> inner(Support support, int every) {
    List<Long> places = Places.even(length, every, support.first().thick());
    return places.subList(1, Math.max(1, places.size() - 1)).stream().map(Long::intValue).toList();
  }

  /// The middles at which a fixed spacing stands a support on this line past those that were found.
  private Set<Integer> further(Support support, int every) {
    var more = new TreeSet<Integer>();
    Leg first = support.first();
    Places.fixed(length, every, middleOf(first), first.thick()).stream()
        .map(Long::intValue)
        .filter(from -> !starts(support).contains(from))
        .forEach(from -> more.add(from + (first.thick() - 1) / 2));
    return more;
  }

  private static List<Integer> starts(Support support) {
    return support.legs().stream().map(Leg::first).toList();
  }

  /// The even spacing that stands each of these supports at exactly its stations, of several the
  /// one nearest to the found spacing, or 0.
  private int evenly(List<Support> group) {
    int best = 0;
    long off = Long.MAX_VALUE;
    int thick = group.stream().mapToInt(support -> support.first().thick()).max().orElseThrow();
    for (int every = Math.max(1, thick); every <= length; every++) {
      int tried = every;
      if (group.stream().allMatch(support -> inner(support, tried).equals(starts(support)))) {
        long bays = group.getFirst().legs().size() + 1L;
        if (Math.abs(every * bays - length) < off) {
          off = Math.abs(every * bays - length);
          best = every;
        }
      }
    }
    return best;
  }

  /// The mean of spacings that differ by two at most, as an even spacing that moves the supports,
  /// else a record for each leg.
  private Spacing nearly(List<Support> group, List<Integer> middles) {
    var gaps = new ArrayList<Integer>();
    for (int i = 1; i < middles.size(); i++) {
      gaps.add(middles.get(i) - middles.get(i - 1));
    }
    var spread = gaps.stream().mapToInt(Integer::intValue).summaryStatistics();
    // An even spacing gives a leg of an odd length other places than one of an even length, which
    // would part the legs of a bent.
    long parities = group.stream().map(support -> support.first().thick() % 2).distinct().count();
    if (spread.getMax() - spread.getMin() > 2 || parities > 1) {
      return EACH;
    }
    int mean = (int) Math.round(spread.getAverage());
    notes.add(
        "No spacing puts the supports where they stand, "
            + (spread.getMin() == spread.getMax()
                ? Integer.toString(spread.getMin())
                : "from " + spread.getMin() + " to " + spread.getMax())
            + " blocks apart, the first at station "
            + starts(group.getFirst()).getFirst()
            + ". They are written as one every "
            + mean
            + ", which a new bridge lays out from its own length.");
    return new Spacing(mean, false);
  }

  /// The fields of the type that say which ends stand on a wall and what it is, and a support at
  /// each end where the walls are thicker than the one station that a bridge builds.
  List<String> abutments(List<Standing.Abutment> found) {
    var fields = new ArrayList<String>();
    if (found.isEmpty()) {
      fields.add("abutments = none");
      return fields;
    }
    Standing.Abutment first = found.getFirst();
    if (found.size() == 1) {
      fields.add("abutments = " + (first.start() ? "start" : "end"));
    }
    // A bridge's walls are of the first record's part and stand as it does, unless the type says.
    Written leading = ordered().filter(record -> !record.lower()).findFirst().orElse(null);
    String role = null;
    if (leading != null
        && requireNonNull(roles.all().get(leading.part())).equals(Turned.written(first.block()))) {
      role = leading.part();
    }
    if (role == null) {
      role = roles.of("abutment", first.block());
      fields.add("abutment = " + role);
    }
    if (first.rock() != (leading == null || leading.rock())) {
      fields.add("abutment_bearing = " + (first.rock() ? "rock" : "ground"));
    }
    for (Standing.Abutment abutment : found) {
      thick(abutment, role);
    }
    return fields;
  }

  private void thick(Standing.Abutment abutment, String role) {
    if (abutment.thick() < 2) {
      return;
    }
    String text =
        "{ part = "
            + role
            + " at = "
            + (abutment.start() ? 0 : 1)
            + " wide = "
            + deck.width()
            + " long = "
            + abutment.thick()
            + (deck.left() + (deck.width() - 1) / 2 == 0
                ? ""
                : " across = " + (deck.left() + (deck.width() - 1) / 2))
            + (abutment.rock() ? "" : " bearing = ground")
            + " }";
    written.add(new Written(Integer.MIN_VALUE, role, abutment.rock(), false, text));
    notes.add(
        "The wall under the "
            + (abutment.start() ? "first" : "last")
            + " end is "
            + abutment.thick()
            + " blocks thick. A bridge builds one, so it is written as a support as well.");
  }
}
