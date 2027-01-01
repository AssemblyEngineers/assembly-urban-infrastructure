package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.SolvedSupport;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;
import urban_infrastructure.words.ReasonWords;
import urban_infrastructure.words.SupportWords;

/// What a builder reads of a bridge's solve: why there is no layout, or the summary for review.
final class BridgeWords {
  private BridgeWords() {}

  /// The most code points of a stop that names a built block beside another reason, where shorter
  /// words can keep it there.
  private static final int LONGEST = 200;

  /// The stop for a bridge that has no layout, with each thing that stands in its way.
  ///
  /// @param widest the length of the span that was too long, where the reason is `max_span`
  static Stopped refused(
      BridgeDesign design, List<SupportPlacement.Stopping> stoppings, OptionalLong widest) {
    String name = design.problem().element().name().text();
    var stops = new ArrayList<Stop>();
    for (SupportPlacement.Stopping stopping : stoppings) {
      Supports.Rejection rejection = stopping.rejection();
      String opening =
          "The bridge " + name + " has no layout: at station " + rejection.station() + ", ";
      String cause =
          built(design, stopping)
              .or(() -> tooLow(stopping))
              .or(() -> stopping.turned().map(water -> "a support would " + water.told()))
              .orElseGet(() -> why(design, rejection.reason(), rejection.crossed()));
      if (stopping.obstruction().isPresent()
          && rejection
              .crossed()
              .filter(below -> design.carries(below) || design.inBeside(below).isPresent())
              .isPresent()) {
        cause += " at " + BridgeCheck.told(stopping.obstruction().get());
      }
      String span =
          rejection.reason().equals("max_span") && widest.isPresent()
              ? ": one span would be " + widest.getAsLong() + " stations"
              : "";
      String reason =
          opening + cause + span + "." + advice(design, rejection.reason(), stopping.still());
      reason = withBlockInTheWay(design, stopping, reason, opening, span);
      Optional<StopSubject> subject = subject(design, stopping);
      stops.add(new Stop(reason, rejection.box(), subject));
    }
    return new Stopped(stops.getFirst().reason(), stops);
  }

  /// The words for a bridge that comes too near what is below it, with what is left and what is
  /// needed. What is crossed may be under the bridge or at the height of it.
  private static Optional<String> tooLow(SupportPlacement.Stopping stopping) {
    String below = stopping.rejection().crossed().map(Name::text).orElse("water");
    return stopping
        .room()
        .map(room ->
            room.left() < 0
                ? "the bridge would take blocks of " + below
                : "the bridge leaves "
                    + room.left()
                    + (room.left() == 1 ? " block" : " blocks")
                    + " clear over "
                    + below
                    + ", which needs "
                    + room.needed()
                    + (stopping.rejection().crossed().isEmpty()
                        ? ". Water at " + BridgeCheck.told(stopping.obstruction().orElseThrow())
                        : ""));
  }

  /// What to do about water. A bridge that could still not stand with `in_water` says so here, so
  /// that nobody sets it only to meet the next stop.
  private static String advice(BridgeDesign design, String word, String still) {
    if (word.equals("turns_water")) {
      return " Move the support or give the water a way.";
    }
    String elsewhere = " or give a type or path that needs no support there.";
    if (word.equals("over_water")) {
      return " Raise the line," + elsewhere;
    }
    if (!word.equals("in_water")) {
      return "";
    }
    if (still.isEmpty()) {
      return " Set in_water = yes," + elsewhere;
    }
    return " With in_water = yes it still could not stand, as "
        + why(design, still, Optional.empty())
        + ". Set in_water = yes and "
        + (still.equals("over_water") ? "raise the line," : "see to that as well,")
        + elsewhere;
  }

  /// The words for something built that `crosses` does not name, with a block that is at fault and
  /// its cell.
  private static Optional<String> built(BridgeDesign design, SupportPlacement.Stopping stopping) {
    if (!stopping.rejection().reason().equals("unnamed")) {
      return Optional.empty();
    }
    return stopping
        .obstruction()
        .map(at -> {
          String block = "the " + blockAt(design, at);
          Builder builder = design.bridgeBlocks(List.of(at)).get(at);
          if (builder == null) {
            return carried(design, at)
                .map(words -> block + words)
                .orElse(block + " is neither known natural ground nor named in crosses");
          }
          String other = builder.element().text();
          return block + " is a block of the bridge " + other + ". Name " + other + " in beside";
        });
  }

  /// What follows a block of an element that another bridge carries. `beside` reads only that
  /// bridge's own blocks, but its link is what lets a solve pass over the rest.
  private static Optional<String> carried(BridgeDesign design, Position at) {
    Builder builder = design.problem().builders(List.of(at)).get(at);
    if (builder == null) {
      return Optional.empty();
    }
    String element = builder.element().text();
    boolean linked = design.carriedBeside(builder.element());
    return design
        .carrier(builder.element())
        .map(bridge -> {
          String words = " is a block of " + element + ", which the bridge " + bridge.text();
          return linked
              ? words + " carries, and crosses does not name " + element
              : words
                  + " carries. Name "
                  + bridge.text()
                  + " in beside if the two stand side by side, or "
                  + element
                  + " in crosses if this deck goes over it";
        });
  }

  /// A stop for the whole layout with the built block that took a place from it, where one did. The
  /// reason itself names no cause there. Where the sentence would be too long with the type's own
  /// words for `max_span`, the shorter ones take their place.
  private static String withBlockInTheWay(
      BridgeDesign design,
      SupportPlacement.Stopping stopping,
      String reason,
      String opening,
      String span) {
    String word = stopping.rejection().reason();
    if (stopping.obstruction().isEmpty() || !word.equals("spacing") && !word.equals("max_span")) {
      return reason;
    }

    Position at = stopping.obstruction().get();
    // A bridge beside is read as air, so it is named where another cell has its block.
    String block =
        design
            .besideAt(at)
            .map(other -> " In the way: " + other.text() + " at " + BridgeCheck.told(at) + ".")
            .orElseGet(
                () -> " In the way: " + blockAt(design, at) + "." + nameInBeside(design, at));
    String told = reason + block;
    return word.equals("max_span") && told.codePointCount(0, told.length()) > LONGEST
        ? opening + ReasonWords.support(word) + span + "." + block
        : told;
  }

  /// The advice where the block at a cell is of a bridge that `beside` does not name.
  private static String nameInBeside(BridgeDesign design, Position at) {
    Builder builder = design.bridgeBlocks(List.of(at)).get(at);
    if (builder == null) {
      return "";
    }
    String other = builder.element().text();
    return " It is a block of the bridge " + other + ". Name " + other + " in beside.";
  }

  /// A block and its cell, as `minecraft:stone at [1, 2, 3]`.
  private static String blockAt(BridgeDesign design, Position at) {
    String block = BridgeCheck.block(design, at).orElseThrow().block();
    return block + " at " + BridgeCheck.told(at);
  }

  /// The words for a reason, with what this bridge knows of it filled in.
  private static String why(BridgeDesign design, String word, Optional<Name> crossed) {
    return switch (word) {
      case "over_road" -> ReasonWords.overRoad(crossed.map(Name::text).orElse("a road"));
      // Said of a support that is left out, and of a bridge that may stand in water and is refused.
      case "over_water" -> ReasonWords.overWater(lowOverWater(design));
      case "built" -> ReasonWords.built(crossed.map(Name::text).orElse("something built"));
      case "on_ground" ->
          ReasonWords.onGround(
              design.type().spec().supports().stream()
                  .anyMatch(support -> support.cap().isPresent()));
      case "max_span" ->
          ReasonWords.maxSpan(
              design.type().spec().maxSpan().orElseThrow(), design.type().name().text());
      default -> ReasonWords.support(word);
    };
  }

  /// What of a type's supports can be too low over water: a cap, a leg that ends in the air or
  /// either. A step of a shaped top is as low as a cap, so a type with `heads` names the top.
  private static String lowOverWater(BridgeDesign design) {
    List<TypeSpec.Support> supports = design.type().spec().supports();
    boolean shaped = supports.stream().anyMatch(support -> !support.heads().isEmpty());
    String top = shaped ? "the top of a support" : "a cap";
    if (supports.stream().noneMatch(support -> support.bearing() == Supports.Bearing.NONE)) {
      return top;
    }
    return shaped || supports.stream().anyMatch(support -> support.cap().isPresent())
        ? top + " or a leg that ends in the air"
        : "a leg that ends in the air";
  }

  /// The member to change for a reason, where one is.
  private static Optional<StopSubject> subject(
      BridgeDesign design, SupportPlacement.Stopping stopping) {
    Name element = design.problem().element().name();
    String word = stopping.rejection().reason();
    Optional<StopSubject> beside =
        stopping.rejection().crossed().filter(_ -> word.equals("built")).flatMap(design::inBeside);
    if (beside.isPresent()) {
      return beside;
    }
    if (word.equals("unnamed")
        && stopping
            .obstruction()
            .filter(at -> !design.bridgeBlocks(List.of(at)).isEmpty())
            .isPresent()) {
      return Optional.of(new StopSubject(element, Bridge.BESIDE.name()));
    }
    return switch (word) {
      case "in_water" -> Optional.of(new StopSubject(element, Bridge.IN_WATER.name()));
      case "keep" -> Optional.of(new StopSubject(element, StructureMembers.KEEP.name()));
      case "built", "unnamed" -> Optional.of(new StopSubject(element, Bridge.CROSSES.name()));
      case "max_span" ->
          Optional.of(
              design.request().choices().span().isPresent()
                  ? new StopSubject(element, Bridge.SPAN.name())
                  : new StopSubject(design.type().name(), new Name("max_span")));
      case "protected" -> Optional.empty();
      default -> Optional.of(design.line().source());
    };
  }

  /// The spans, what hangs over an end without an abutment, every support that is not where the
  /// type wants it and what was checked.
  static String summary(
      BridgeDesign design,
      Supports.Answer.Placed placed,
      TypeLayout layout,
      List<Position> trees,
      Set<Integer> lying) {
    var text = new StringBuilder();
    List<int[]> held = held(design, layout, lying, placed.rested());
    // Only a carried stretch can have nothing to bridge: a path of its own is the bridge's to
    // build.
    if (!design.carried().stretch().isEmpty()
        && lying.size() == design.line().last() - design.line().first() + 1) {
      nothingToBridge(text, design);
    } else {
      tellSpans(text, spans(held), placed.longestSpan());
    }
    tellOpen(text, design, held);
    List<SolvedSupport> legs = layout.line().supports();
    int i = 0;
    while (i < legs.size()) {
      int from = i;
      while (i < legs.size() && same(legs.get(from), legs.get(i))) {
        i++;
      }
      tell(text, design, placed, legs.subList(from, i));
    }
    StructureWords.tellFelled(text, trees);
    return text.toString();
  }

  /// A peer gives only a name, so ask who built the blocks that kept a support out before
  /// suggesting a tunnel. A cellar in the same column is no evidence of a tunnel.
  static String crossingAdvice(BridgeDesign design, SupportRounds.Outcome placed) {
    if (placed.taken().isEmpty()
        || !(placed.answer() instanceof Supports.Answer.Placed answer)
        || answer.places().stream().noneMatch(place -> place.move() != 0)) {
      return "";
    }
    var problem = design.problem();
    var builders = problem.builders(placed.taken());
    if (builders.isEmpty()) {
      return "";
    }
    var tunnels = problem.peers(Tunnel.KIND).stream().map(element -> element.name()).toList();
    for (Position at : placed.taken()) {
      Builder builder = builders.get(at);
      if (builder != null && tunnels.contains(builder.element())) {
        return " Name "
            + builder.element().text()
            + " in crosses to keep the supports clear of the tunnel from the first solve.";
      }
    }
    var bridges = design.bridgeBlocks(placed.taken());
    for (Position at : placed.taken()) {
      Builder builder = bridges.get(at);
      if (builder != null) {
        return " Name "
            + builder.element().text()
            + " in beside to keep the supports clear of it from the first solve.";
      }
    }
    return "";
  }

  private static void tellSpans(StringBuilder text, int spans, long longest) {
    if (spans == 0) {
      text.append("No span.");
      return;
    }
    text.append(spans)
        .append(spans == 1 ? " span" : " spans, the longest")
        .append(spans == 1 ? " of " : " ")
        .append(longest)
        .append(longest == 1 ? " station." : " stations.");
  }

  private static void nothingToBridge(StringBuilder text, BridgeDesign design) {
    StructureLine line = design.line();
    Name host = design.problem().element().element(StructureMembers.CARRIES.name());
    text.append("Nothing to bridge: the ground reaches the deck of ")
        .append(host.text())
        .append(" everywhere from station ")
        .append(line.first())
        .append(" to station ")
        .append(line.last())
        .append('.');
  }

  /// Says how much of the deck hangs over each end that has no abutment, or that it hangs free
  /// where nothing holds any of it.
  private static void tellOpen(StringBuilder text, BridgeDesign design, List<int[]> held) {
    TypeSpec.Ends ends = design.type().spec().abutments();
    int length = design.line().last() - design.line().first();
    if (held.isEmpty()) {
      hangs(text, length + 1, "free");
      return;
    }
    int first = held.getFirst()[0];
    int last = held.stream().mapToInt(stations -> stations[1]).max().orElseThrow();
    if (!ends.atStart() && first > 0) {
      hangs(text, first, "over the open start");
    }
    if (!ends.atEnd() && last < length) {
      hangs(text, length - last, "over the open end");
    }
  }

  private static void hangs(StringBuilder text, int stations, String where) {
    text.append(' ')
        .append(stations)
        .append(stations == 1 ? " station hangs " : " stations hang ")
        .append(where)
        .append('.');
  }

  /// The first and last station of the stretch that each abutment and standing support covers.
  private static List<int[]> held(
      BridgeDesign design, TypeLayout layout, Set<Integer> lying, Set<Integer> rested) {
    TypeSpec.Ends ends = design.type().spec().abutments();
    int length = design.line().last() - design.line().first();
    var held = new ArrayList<int[]>();
    if (ends.atStart()) {
      held.add(new int[] {0, 0});
    }
    if (ends.atEnd()) {
      held.add(new int[] {length, length});
    }
    for (Placement support : layout.placements()) {
      if (!support.leftOut()) {
        held.add(new int[] {support.from(), support.to()});
      }
    }
    lying.forEach(station -> held.add(new int[] {station, station}));
    rested.forEach(station -> held.add(new int[] {station, station}));
    held.sort(Comparator.comparingInt(stations -> stations[0]));
    return held;
  }

  /// The openings between what holds the deck.
  private static int spans(List<int[]> held) {
    int spans = 0;
    int end = held.isEmpty() ? 0 : held.getFirst()[1];
    for (int[] next : held) {
      if (next[0] - end > 1) {
        spans++;
      }
      end = Math.max(end, next[1]);
    }
    return spans;
  }

  private static boolean same(SolvedSupport first, SolvedSupport other) {
    return first.entry() == other.entry() && first.planned() == other.planned();
  }

  /// The sentences for one support, which [SupportWords] makes from its legs and its cap.
  private static void tell(
      StringBuilder text,
      BridgeDesign design,
      Supports.Answer.Placed placed,
      List<SolvedSupport> legs) {
    Supports.Place place = place(placed, legs.getFirst());
    boolean allTaken = legs.stream().allMatch(BridgeWords::taken);
    boolean capped = design.type().spec().supports().get(place.row()).cap().isPresent();

    // A support none of whose legs has a block to set counts as placed, as its cap lies on rock or
    // it stands at a fixed place that the ground holds. Without a cap it sets nothing, and is
    // listed as left out.
    boolean onCap = allTaken && !place.leftOut() && (capped || place.move() != 0);
    String why = onCap && place.move() != 0 ? why(design, place.reason(), place.crossed()) : "";

    var support =
        new SupportWords.Support(
            place.wanted(),
            station(place),
            legs.stream().map(leg -> leg(design, place, leg)).toList(),
            onCap,
            why);
    SupportWords.tell(support).forEach(told -> text.append(' ').append(told.sentence()));
  }

  private static SupportWords.Leg leg(
      BridgeDesign design, Supports.Place place, SolvedSupport leg) {
    SupportWords.Fate fate =
        switch (leg.outcome()) {
          case SolvedSupport.PLACED -> SupportWords.Fate.STANDS;
          case SolvedSupport.MOVED -> SupportWords.Fate.MOVED;
          default -> taken(leg) ? SupportWords.Fate.TAKEN : SupportWords.Fate.LEFT_OUT;
        };
    String why = fate == SupportWords.Fate.STANDS ? "" : why(design, leg.reason(), place.crossed());
    return new SupportWords.Leg(leg.side(), fate, why);
  }

  /// Whether the ground takes all of a leg, so that it sets no block.
  private static boolean taken(SolvedSupport leg) {
    return leg.outcome() == SolvedSupport.SKIPPED && leg.reason().equals("on_ground");
  }

  /// The station that a support stands at.
  static int station(Supports.Place place) {
    return place.wanted() + place.move();
  }

  static Supports.Place place(Supports.Answer.Placed placed, SolvedSupport leg) {
    return placed.places().stream()
        .filter(place -> place.row() == leg.entry() && place.wanted() == leg.planned())
        .findFirst()
        .orElseThrow();
  }
}
