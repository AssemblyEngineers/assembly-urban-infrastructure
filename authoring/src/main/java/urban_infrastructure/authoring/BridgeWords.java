package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.SolvedSupport;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.check.CheckReport;

/// What a builder reads of a bridge's solve: why there is no layout, or the summary for review.
final class BridgeWords {
  /// How many felled trees a summary names.
  private static final int TREES_TOLD = 8;

  private BridgeWords() {}

  /// The stop for a bridge that has no layout, with each thing that stands in its way.
  ///
  /// @param widest the length of the span that was too long, where the reason is `max_span`
  static Stopped refused(
      BridgeDesign design, List<SupportPlacement.Stopping> stoppings, OptionalLong widest) {
    String name = design.problem().element().name().text();
    var stops = new ArrayList<Stop>();
    for (SupportPlacement.Stopping stopping : stoppings) {
      Supports.Rejection rejection = stopping.rejection();
      String reason =
          "The bridge "
              + name
              + " has no layout: at station "
              + rejection.station()
              + ", "
              + built(design, rejection)
                  .or(() -> tooLow(stopping))
                  .orElseGet(() -> why(design, rejection.reason(), rejection.crossed()))
              + (rejection.reason().equals("max_span") && widest.isPresent()
                  ? ": one span would be " + widest.getAsLong() + " stations"
                  : "")
              + "."
              + advice(design, rejection.reason(), stopping.still());
      Optional<StopSubject> subject = subject(design, rejection.reason());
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
                    + room.needed());
  }

  /// What to do about water. A bridge that could still not stand with `in_water` says so here, so
  /// that nobody sets it only to meet the next stop.
  private static String advice(BridgeDesign design, String word, String still) {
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

  /// The words for something built that `crosses` does not name, with the first such block and its
  /// cell.
  private static Optional<String> built(BridgeDesign design, Supports.Rejection rejection) {
    if (!rejection.reason().equals("unnamed")) {
      return Optional.empty();
    }
    Box box = rejection.box();
    Predicate<String> natural = SupportWorld.naturalBlocks(design.ground());
    for (long x = box.min().x(); x <= box.max().x(); x++) {
      for (long z = box.min().z(); z <= box.max().z(); z++) {
        for (long y = box.min().y(); y <= box.max().y(); y++) {
          var at = new Position(x, y, z);
          Optional<String> block =
              BridgeCheck.block(design, at)
                  .map(BlockState::block)
                  .filter(id -> !SupportBlocks.AIR.contains(id) && !natural.test(id))
                  .filter(_ -> !design.builtByHost(at));
          if (block.isPresent()) {
            return Optional.of(
                "the "
                    + block.get()
                    + " at "
                    + BridgeCheck.told(at)
                    + " is neither known natural ground nor named in crosses");
          }
        }
      }
    }
    return Optional.empty();
  }

  private static String why(BridgeDesign design, String word, Optional<Name> crossed) {
    String named = crossed.map(Name::text).orElse("a road");
    return switch (word) {
      case "over_road" -> named + " is in the way, with the clear height over it";
      // Said of a support that is left out, and of a bridge that may stand in water and is refused.
      case "over_water" -> lowOverWater(design) + " would be too low over water";
      case "in_water" -> "a support would stand in water, and in_water is not yes";
      case "keep" -> "a keep box is in the way";
      case "protected" -> "a box the site protects is in the way";
      case "built" -> crossed.map(Name::text).orElse("something built") + " is in the way";
      case "no_bearing" -> "nothing under a support bears it";
      case "on_ground" ->
          design.type().spec().supports().stream().anyMatch(support -> support.cap().isPresent())
              ? "the ground takes every leg and no cap rests on rock"
              : "the ground takes every leg";
      case "loose_cap" -> "part of a cap would be held by nothing";
      // Also a natural block that the tables do not know, such as ice.
      case "unnamed" -> "a block there is neither known natural ground nor named in crosses";
      case "spacing" -> "no layout keeps the least distance between supports";
      case "max_span" ->
          "no layout keeps every span within max_span, "
              + design.type().spec().maxSpan().orElseThrow()
              + ", of the type "
              + design.type().name().text();
      case "long" -> "a support is longer than the bridge";
      // A column is read downward, so this is mostly the bottom of the site.
      case "uncaptured" -> "the site ends before any rock bears the bridge";
      default -> word;
    };
  }

  /// What of a type's supports can be too low over water: a cap, a leg that ends in the air or
  /// either.
  private static String lowOverWater(BridgeDesign design) {
    List<TypeSpec.Support> supports = design.type().spec().supports();
    if (supports.stream().noneMatch(support -> support.bearing() == Supports.Bearing.NONE)) {
      return "a cap";
    }
    return supports.stream().anyMatch(support -> support.cap().isPresent())
        ? "a cap or a leg that ends in the air"
        : "a leg that ends in the air";
  }

  /// The member to change for a reason, where one is.
  private static Optional<StopSubject> subject(BridgeDesign design, String word) {
    Name element = design.problem().element().name();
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
      Set<Integer> lying,
      CheckReport report) {
    var text = new StringBuilder();
    List<int[]> held = held(design, layout, lying, placed.rested());
    // Only a carried stretch can have nothing to bridge: a path of its own is the bridge's to
    // build.
    if (!design.stretch().isEmpty()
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
    tellFelled(text, trees);
    text.append(design.line().positionsTold(design.problem().element()));
    return text.append(" Checked: ").append(String.join(", ", report.ran())).append('.').toString();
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

  /// Says which trees the bridge fells, so that somebody can see them before accepting.
  private static void tellFelled(StringBuilder text, List<Position> trees) {
    if (trees.isEmpty()) {
      return;
    }
    int told = Math.min(trees.size(), TREES_TOLD);
    text.append(" Fells ")
        .append(trees.size())
        .append(trees.size() == 1 ? " tree, at " : " trees, at ")
        .append(
            trees.subList(0, told).stream()
                .map(BridgeCheck::told)
                .collect(Collectors.joining(", ")));
    if (trees.size() > told) {
      text.append(" and ").append(trees.size() - told).append(" more");
    }
    text.append('.');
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

  /// One sentence for each leg of a support that moved or was left out, or one for them all where
  /// they fared alike.
  private static void tell(
      StringBuilder text,
      BridgeDesign design,
      Supports.Answer.Placed placed,
      List<SolvedSupport> legs) {
    Supports.Place place = place(placed, legs.getFirst());
    if (legs.stream().allMatch(BridgeWords::taken)) {
      rests(text, design, place);
      return;
    }
    boolean alike =
        legs.stream()
                .map(leg -> leg.outcome() + " " + leg.reason() + " " + leg.firstStation())
                .distinct()
                .count()
            == 1;
    for (SolvedSupport leg : alike ? legs.subList(0, 1) : legs) {
      if (leg.outcome() == SolvedSupport.PLACED) {
        continue;
      }
      String subject =
          alike
              ? "The support"
              : "The " + (leg.side() == SolvedSupport.LEFT ? "left" : "right") + " leg";
      text.append(' ').append(subject).append(" wanted at station ").append(leg.planned());
      if (leg.outcome() == SolvedSupport.MOVED) {
        text.append(" stands at station ").append(station(place));
      } else {
        text.append(" is left out");
      }
      text.append(": ")
          .append(taken(leg) ? "the ground takes it" : why(design, leg.reason(), place.crossed()))
          .append('.');
    }
  }

  /// A support none of whose legs has a block to set, as its cap lies on rock or it stands at a
  /// fixed place that the ground holds. It counts as placed. Without a cap it sets nothing, and is
  /// listed as left out.
  private static void rests(StringBuilder text, BridgeDesign design, Supports.Place place) {
    text.append(" The support wanted at station ").append(place.wanted());
    boolean capped = design.type().spec().supports().get(place.row()).cap().isPresent();
    if (place.leftOut() || !capped && place.move() == 0) {
      text.append(" is left out: the ground takes every leg.");
      return;
    }
    if (place.move() != 0) {
      text.append(" stands at station ")
          .append(station(place))
          .append(": ")
          .append(why(design, place.reason(), place.crossed()))
          .append(". It");
    }
    text.append(" rests on rock, which takes every leg.");
  }

  /// Whether the ground takes all of a leg, so that it sets no block.
  private static boolean taken(SolvedSupport leg) {
    return leg.outcome() == SolvedSupport.SKIPPED && leg.reason().equals("on_ground");
  }

  /// The station that a support stands at.
  private static int station(Supports.Place place) {
    return place.wanted() + place.move();
  }

  private static Supports.Place place(Supports.Answer.Placed placed, SolvedSupport leg) {
    return placed.places().stream()
        .filter(place -> place.row() == leg.entry() && place.wanted() == leg.planned())
        .findFirst()
        .orElseThrow();
  }
}
