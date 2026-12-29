package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntToLongFunction;
import org.assemblyengine.extension.api.space.Position;

/// Where the supports of a type stand: the places the type wants, each as the ground answers it.
final class SupportPlaces {
  private final Frame frame;

  /// The guides and the height under them that a leg's top is counted from.
  private final GuideLayout guides;

  private final IntToLongFunction under;
  private final List<Placement> placed = new ArrayList<>();
  private final Map<Ratio, Integer> moved = new TreeMap<>();

  private SupportPlaces(Frame frame, GuideLayout guides, IntToLongFunction under) {
    this.frame = frame;
    this.guides = guides;
    this.under = under;
  }

  /// @param guides the layout of the guides, before it has laid them
  /// @param under the soffit of a bridge's deck, or the top of a wall, by line station
  static SupportPlaces of(Frame frame, GuideLayout guides, IntToLongFunction under) {
    var places = new SupportPlaces(frame, guides, under);
    for (int i = 0; i < frame.spec.supports().size(); i++) {
      places.entry(i, frame.spec.supports().get(i));
    }
    places.judgeHeld();
    return places;
  }

  /// Judges the ground under each support that a guide moves across, now that every support has
  /// moved. The move of a later support changes where the guide takes an earlier one.
  private void judgeHeld() {
    placed.replaceAll(place -> {
      TypeSpec.Support support = frame.spec.supports().get(place.entry());
      if (place.leftOut() || !movedAcross(support) || bears(support, place.from(), moved)) {
        return place;
      }
      return new Placement(
          place.entry(), place.planned(), place.from(), place.thick(), "no_bearing", true);
    });
  }

  /// Whether the guide that a support holds up changes across, and so takes the support with it.
  private boolean movedAcross(TypeSpec.Support support) {
    return support.to().flatMap(frame.spec::guide).filter(TypeSpec.Guide::swings).isPresent();
  }

  /// Every place of every support, in the order of the records and then along the line.
  List<Placement> all() {
    return placed;
  }

  /// How far each `at` of a support with `to` was moved by the ground.
  Map<Ratio, Integer> moved() {
    return moved;
  }

  /// The stations of each span between the repeated supports: the first starts at the structure's
  /// first station and the last ends at its last, and no span holds a support's own stations.
  List<long[]> spans() {
    var spans = new ArrayList<long[]>();
    long start = 0;
    for (Placement place : placed) {
      if (frame.spec.supports().get(place.entry()).every() > 0 && !place.leftOut()) {
        if (place.from() > start) {
          spans.add(new long[] {start, place.from() - 1});
        }
        start = place.to() + 1;
      }
    }
    if (start <= frame.length) {
      spans.add(new long[] {start, frame.length});
    }
    return spans;
  }

  private void entry(int row, TypeSpec.Support support) {
    if (support.thick() > frame.length + 1) {
      throw frame.stop(
          "supports",
          row,
          "long",
          "long is "
              + support.thick()
              + ", more than the "
              + (frame.length + 1)
              + " stations of the structure");
    }
    // A wall too short for two places of a record that would share their stations gets the ones
    // that fit. A bridge leaves out only a place that is wanted twice.
    long apart = frame.spec.kind() == StructureType.Kind.WALL ? support.thick() : 1;
    long next = 0;
    for (long wanted : wanted(support)) {
      if (wanted >= next) {
        place(row, support, (int) wanted);
        next = wanted + apart;
      }
    }
  }

  /// The first station of each place the type wants.
  private List<Long> wanted(TypeSpec.Support support) {
    long length = frame.length;
    long thick = support.thick();
    if (support.at() != null) {
      return List.of(fixed(support, length));
    }

    long every = frame.request.choices().span().orElse(support.every());
    if (support.fixed()) {
      return Places.fixed(length, every, support.start(), thick);
    }
    boolean wall = frame.spec.kind() == StructureType.Kind.WALL;
    if (wall && length < support.least()) {
      return List.of(Places.block(Ratio.of(length, 2), length, thick));
    }
    List<Long> places = Places.even(length, every, thick);
    // A bridge has nothing that repeats at its two ends.
    return wall ? places : places.subList(1, places.size() - 1);
  }

  /// The first station of the place where a support with `at` is wanted, counted from the
  /// structure's first. A move is the stations from here to the first station of the support.
  static long fixed(TypeSpec.Support support, long length) {
    return Places.block(requireNonNull(support.at()).times(length), length, support.thick());
  }

  private void place(int row, TypeSpec.Support support, int from) {
    int thick = (int) support.thick();
    int planned = Places.middle(from, thick, frame.length);
    Position at = frame.walk.station(frame.first + planned).at();
    var middle = new Position(at.x(), frame.world(frame.line(frame.first + planned)), at.z());
    Ground.Stand stand =
        frame
            .request
            .ground()
            .stand(
                new Ground.SupportPlace(
                    row,
                    support.part().text(),
                    frame.first + planned,
                    thick,
                    middle,
                    support.at() == null ? 0 : support.within(),
                    support.least()));
    if (stand.leftOut()) {
      placed.add(new Placement(row, planned, from, thick, stand.reason(), true));
      return;
    }
    if (support.at() != null && Math.abs(stand.move()) > support.within()) {
      throw new IllegalArgumentException(
          "the ground moved a support " + stand.move() + " stations, more than its within");
    }

    int settled = Math.max(0, Math.min(from + stand.move(), frame.length + 1 - thick));
    Map<Ratio, Integer> follows = new TreeMap<>(moved);
    if (support.at() != null && support.to().isPresent() && settled != from) {
      follows.put(support.at(), settled - from);
    }
    // A support that a guide moves across is judged once every support has moved, in judgeHeld.
    if (!movedAcross(support) && !bears(support, settled, follows)) {
      placed.add(new Placement(row, planned, settled, thick, "no_bearing", true));
      return;
    }
    placed.add(new Placement(row, planned, settled, thick, stand.reason(), false));
    if (support.at() != null && support.to().isPresent() && settled != from) {
      moved.put(support.at(), settled - from);
    }
  }

  /// Whether every block under the legs of a support at a place, their footings included, finds
  /// bearing. A support with one that does not is left out whole and holds nothing. One that may
  /// end in the air needs none.
  ///
  /// @param follows the moves that the guide it holds up has made
  private boolean bears(TypeSpec.Support support, int from, Map<Ratio, Integer> follows) {
    if (support.bearing() == Supports.Bearing.NONE) {
      return true;
    }
    long out = support.footing().isPresent() ? support.footingOut() : 0;
    int middle = Places.middle(from, (int) support.thick(), frame.length);
    IntToLongFunction moved = sign -> GuideLayout.under(frame, support, sign, middle, follows);
    List<LegShapes.Shape> legs =
        frame
            .shapes()
            .of(
                SupportLayout.offsets(frame, support, moved),
                SupportLayout.holds(frame, support, moved),
                new LegShapes.Placed(from, (int) support.thick(), out),
                () -> reached(support, frame.first + middle, follows));
    return legs.stream()
        .flatMap(leg -> leg.pieces().stream())
        .allMatch(piece -> bears(piece.columns(), support.bearing()));
  }

  /// The world height of the highest block of the legs of a support with its middle at a station.
  private long reached(TypeSpec.Support support, int station, Map<Ratio, Integer> follows) {
    var held = new ArrayList<GuideRun>();
    for (int i = 0; i < frame.spec.guides().size(); i++) {
      if (support.to().filter(frame.spec.guides().get(i).name()::equals).isPresent()) {
        held.addAll(guides.runs(i, follows));
      }
    }
    return SupportLayout.reached(frame, support, station, under, held);
  }

  private boolean bears(List<Position> blocks, Supports.Bearing bearing) {
    Ground ground = frame.request.ground();
    return blocks.stream().allMatch(at -> ground.bearing(at.x(), at.z(), bearing).isPresent());
  }

  int middleOf(Placement place) {
    return frame.first + Places.middle(place.from(), place.thick(), frame.length);
  }
}
