package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import org.assemblyengine.studio.api.Jobs;
import org.assemblyengine.studio.api.ProfileSource;
import org.assemblyengine.studio.api.Registration;

/// The structure along its line: its deck, the ground, the roads and water below with the clear
/// height over each, and its supports. Distances are blocks from the structure's first station, so
/// that a station covers the block from its number less the first one.
///
/// Studio reads and subscribes on the event thread, where every change is made.
final class StructureProfile implements ProfileSource {
  private final List<Runnable> listeners = new ArrayList<>();

  private ShownStructure shown;
  private OptionalDouble selected = OptionalDouble.empty();
  private List<Line> lines = List.of();
  private List<Band> bands = List.of();
  private List<Marker> markers = List.of();

  /// Draws a structure, or none for null. The station marked stays until there is none, which
  /// [StructureView] shows between two structures.
  void show(ShownStructure next) {
    if (next == null) {
      selected = OptionalDouble.empty();
    }
    shown = next;
    var drawnLines = new ArrayList<Line>();
    var drawnBands = new ArrayList<Band>();
    var drawnMarkers = new ArrayList<Marker>();
    if (next != null) {
      deck(next, drawnLines, drawnBands);
      ground(next, drawnLines);
      crossings(next, drawnBands, drawnMarkers);
      supports(next.drawing(), drawnMarkers);
    }
    lines = List.copyOf(drawnLines);
    bands = List.copyOf(drawnBands);
    markers = List.copyOf(drawnMarkers);
    publish();
  }

  /// Marks a station of the structure shown.
  void select(int station) {
    if (shown == null) return;
    selected = OptionalDouble.of(station - shown.drawing().first() + 0.5);
    publish();
  }

  private void publish() {
    for (Runnable listener : List.copyOf(listeners)) {
      listener.run();
    }
  }

  private static void deck(ShownStructure shown, List<Line> lines, List<Band> bands) {
    Drawing drawing = shown.drawing();
    String label = shown.stale() ? "Deck, last solve" : "Deck";
    for (int[] run : runs(drawing, station -> both(drawing, station))) {
      var top = steps(drawing, run, station -> drawing.height("deck_top", station).orElse(0) + 1);
      var under = steps(drawing, run, station -> drawing.height("soffit", station).orElse(0));
      lines.add(new Line(label, top, shown.color("text-primary")));
      bands.add(new Band("Deck depth", top, under, shown.color("text-secondary")));
    }
  }

  private static void ground(ShownStructure shown, List<Line> lines) {
    Drawing drawing = shown.drawing();
    for (int[] run : runs(drawing, station -> drawing.height("ground", station).isPresent())) {
      var top = steps(drawing, run, station -> drawing.height("ground", station).orElse(0) + 1);
      lines.add(new Line("Ground", top, shown.color("earth-fill-muted")));
    }
  }

  private static boolean both(Drawing drawing, int station) {
    return drawing.height("deck_top", station).isPresent()
        && drawing.height("soffit", station).isPresent();
  }

  /// The first and last station of each run of stations that have something.
  private static List<int[]> runs(Drawing drawing, IntPredicate present) {
    var runs = new ArrayList<int[]>();
    int[] run = null;
    for (int station = drawing.first(); station <= drawing.last(); station++) {
      if (!present.test(station)) {
        run = null;
      } else if (run == null) {
        run = new int[] {station, station};
        runs.add(run);
      } else {
        run[1] = station;
      }
    }
    return runs;
  }

  /// A level step for each station of a run.
  private static List<Point> steps(Drawing drawing, int[] run, IntUnaryOperator height) {
    var points = new ArrayList<Point>();
    for (int station = run[0]; station <= run[1]; station++) {
      int distance = station - drawing.first();
      points.add(new Point(distance, height.applyAsInt(station)));
      points.add(new Point(distance + 1.0, height.applyAsInt(station)));
    }
    return points;
  }

  /// Each road and water as a band a block thick, and the clear height over it as a marker. The
  /// band is named by that height, because Studio leaves a marker's label off the chart where it
  /// would cover another and always lists a band's in the key.
  private static void crossings(ShownStructure shown, List<Band> bands, List<Marker> markers) {
    Drawing drawing = shown.drawing();
    var alike = new HashMap<String, Integer>();
    for (Drawing.Band band : drawing.bands()) {
      double from = band.first() - drawing.first();
      double to = band.last() - drawing.first() + 1.0;
      double surface = band.surface() + 1.0;
      String color = shown.color(band.water() ? "cad-protection" : "text-muted");
      bands.add(
          new Band(
              shown.clearance(band),
              List.of(new Point(from, surface), new Point(to, surface)),
              List.of(new Point(from, band.surface()), new Point(to, band.surface())),
              shown.tooLow(band) ? "cad-conflict" : color));

      int middle = (band.first() + band.last()) / 2;
      // Two passes of one road can begin at the same station, and a marker's id is its own.
      String id = "clear:" + band.kind() + ":" + band.name() + ":" + band.first();
      int nth = alike.merge(id, 1, Integer::sum);
      markers.add(
          new Marker(
              nth == 1 ? id : id + ":" + nth,
              middle - drawing.first() + 0.5,
              surface,
              surface + band.found(),
              shown.clearance(band),
              shown.tooLow(band) ? MarkerState.WARNING : MarkerState.NORMAL,
              Optional.of(cells(drawing, band))));
    }
  }

  /// The cells that are clear over a road or water, for Studio to frame.
  private static Jobs.Box cells(Drawing drawing, Drawing.Band band) {
    int minX = Integer.MAX_VALUE;
    int minZ = Integer.MAX_VALUE;
    int maxX = Integer.MIN_VALUE;
    int maxZ = Integer.MIN_VALUE;
    for (int station = band.first(); station <= band.last(); station++) {
      Drawing.Column column = drawing.column(station);
      minX = Math.min(minX, column.x());
      minZ = Math.min(minZ, column.z());
      maxX = Math.max(maxX, column.x());
      maxZ = Math.max(maxZ, column.z());
    }
    return new Jobs.Box(
        new Jobs.Cell(minX, band.surface(), minZ),
        new Jobs.Cell(maxX, band.surface() + Math.max(band.found(), 1), maxZ));
  }

  /// One marker for the legs of a support that fared alike.
  private static void supports(Drawing drawing, List<Marker> markers) {
    var alike = new LinkedHashMap<String, List<Drawing.Mark>>();
    for (Drawing.Mark mark : drawing.marks()) {
      String id = "support:" + mark.station() + ":" + mark.planned() + ":" + mark.outcome();
      alike.computeIfAbsent(id, _ -> new ArrayList<>()).add(mark);
    }
    alike.forEach((id, legs) -> {
      Drawing.Mark first = legs.getFirst();
      int low = legs.stream().mapToInt(leg -> StructureLayers.bottom(drawing, leg)).min().orElse(0);
      int high = legs.stream().mapToInt(leg -> StructureLayers.top(drawing, leg)).max().orElse(0);
      var min =
          new Jobs.Cell(
              legs.stream().mapToInt(Drawing.Mark::x).min().orElse(0),
              low,
              legs.stream().mapToInt(Drawing.Mark::z).min().orElse(0));
      var max =
          new Jobs.Cell(
              legs.stream().mapToInt(Drawing.Mark::x).max().orElse(0),
              Math.max(low, high - 1),
              legs.stream().mapToInt(Drawing.Mark::z).max().orElse(0));
      String label = first.skipped() ? "Left out" : first.moved() ? "Moved" : "Support";
      MarkerState state =
          first.skipped()
              ? MarkerState.SKIPPED
              : first.moved() ? MarkerState.MOVED : MarkerState.NORMAL;
      markers.add(
          new Marker(
              id,
              first.station() - drawing.first() + 0.5,
              low,
              Math.max(low, high),
              label + " " + first.station(),
              state,
              Optional.of(new Jobs.Box(min, max))));
    });
  }

  @Override
  public List<Line> lines() {
    return lines;
  }

  @Override
  public List<Band> bands() {
    return bands;
  }

  @Override
  public List<Marker> markers() {
    return markers;
  }

  @Override
  public Optional<String> element() {
    return Optional.ofNullable(shown).map(ShownStructure::name);
  }

  @Override
  public OptionalDouble selectedAt() {
    return selected;
  }

  @Override
  public Registration listen(Runnable changed) {
    listeners.add(changed);
    var open = new boolean[] {true};
    return () -> {
      if (open[0]) {
        open[0] = false;
        listeners.remove(changed);
      }
    };
  }

  /// A marker is framed by Studio before this, so both picks only mark the station.
  @Override
  public void picked(Pick pick) {
    if (shown == null) return;
    selected = OptionalDouble.of(pick.distance());
    publish();
  }
}
