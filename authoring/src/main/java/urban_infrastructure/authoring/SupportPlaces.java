package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;

/// Where the supports of a type stand: the places the type wants, each as the ground answers it.
final class SupportPlaces {
  private final Frame frame;
  private final List<Placement> placed = new ArrayList<>();
  private final Map<Ratio, Integer> moved = new TreeMap<>();

  private SupportPlaces(Frame frame) {
    this.frame = frame;
  }

  static SupportPlaces of(Frame frame) {
    var places = new SupportPlaces(frame);
    for (int i = 0; i < frame.spec.supports().size(); i++) {
      places.entry(i, frame.spec.supports().get(i));
    }
    return places;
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
    int previous = -1;
    for (long wanted : wanted(support)) {
      if (wanted != previous) {
        place(row, support, (int) wanted);
        previous = (int) wanted;
      }
    }
  }

  /// The first station of each place the type wants.
  private List<Long> wanted(TypeSpec.Support support) {
    long length = frame.length;
    long thick = support.thick();
    if (support.at() != null) {
      return List.of(Places.block(support.at().times(length), length, thick));
    }

    boolean wall = frame.spec.kind() == StructureType.Kind.WALL;
    if (wall && length < support.least()) {
      return List.of(Places.block(Ratio.of(length, 2), length, thick));
    }
    long every = frame.request.choices().span().orElse(support.every());
    List<Long> places = Places.even(length, every, thick);
    // A bridge has its abutments at the two ends.
    return wall ? places : places.subList(1, places.size() - 1);
  }

  private void place(int row, TypeSpec.Support support, int from) {
    int thick = (int) support.thick();
    int planned = middle(from, thick);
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
    if (!bears(support, settled)) {
      placed.add(new Placement(row, planned, settled, thick, "no_bearing", true));
      return;
    }
    placed.add(new Placement(row, planned, settled, thick, stand.reason(), false));
    if (support.at() != null && support.to().isPresent() && settled != from) {
      moved.put(support.at(), settled - from);
    }
  }

  /// Whether every block under the legs of a support at a place, their footings included, finds
  /// bearing. A support with one that does not is left out whole and holds nothing.
  private boolean bears(TypeSpec.Support support, int from) {
    long out = support.footing().isPresent() ? support.footingOut() : 0;
    long start = Math.max(0, from - out);
    long end = Math.min(frame.length, from + support.thick() - 1 + out);
    for (int sign : Frame.signs(support.side())) {
      List<Long> columns = frame.across(sign, support.across(), support.wide());
      for (long across = columns.getFirst() - out; across <= columns.getLast() + out; across++) {
        for (long k = start; k <= end; k++) {
          if (!bears(frame.walk.stretch(across, frame.first + (int) k))) {
            return false;
          }
        }
      }
    }
    return true;
  }

  private boolean bears(List<Position> blocks) {
    Ground ground = frame.request.ground();
    return blocks.stream().allMatch(at -> ground.bearing(at.x(), at.z()).isPresent());
  }

  /// The middle station of a thing: of two, the one nearer the middle of the structure, else the
  /// earlier.
  private int middle(int from, int thick) {
    int low = from + (thick - 1) / 2;
    if (thick % 2 == 1) {
      return low;
    }
    return Math.abs(2 * (low + 1) - frame.length) < Math.abs(2 * low - frame.length)
        ? low + 1
        : low;
  }

  int middleOf(Placement place) {
    return frame.first + middle(place.from(), place.thick());
  }
}
