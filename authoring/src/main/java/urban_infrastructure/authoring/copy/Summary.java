package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// What a survey says of what it found and of what it is unsure of, a line each.
final class Summary {
  /// The run that a bridge climbs one block in, unless it writes `max_grade`.
  static final int STEEPEST = 6;

  /// The most places that a line names.
  private static final int NAMED = 3;

  /// The fewest blocks high that a column which was not read as a support is counted as a leg: less
  /// is a footing or a kerb.
  private static final int LEAST_LEG = 3;

  private final List<String> lines = new ArrayList<>();
  private final List<Stop> stops = new ArrayList<>();

  private Summary() {}

  /// The lines and the places of a proposal.
  record Written(String text, List<Stop> stops) {}

  static Written of(
      Shape shape,
      String name,
      BridgeProposal.Text text,
      List<String> notes,
      BridgeComparison compared,
      BoxReader.Read read) {
    var summary = new Summary();
    if (shape.points().size() == 2) {
      summary.lacking(shape, compared);
    }
    summary.found(shape, name, text.braces());
    if (shape.points().size() > 2) {
      summary.lacking(shape, compared);
    }
    summary.compared(compared);
    summary.steps(shape.reading().steps());
    notes.stream().distinct().forEach(summary.lines::add);
    summary.curved(shape);
    summary.differing(shape, text.inDeck(), compared);
    summary.others(shape);
    summary.aside(shape, compared);
    summary.unplaced(shape, compared);
    summary.data(read);
    summary.resting(shape, read);
    return new Written(String.join("\n", summary.lines), summary.stops);
  }

  /// The legs that the copy does not have where they were found, which comes before all else. A leg
  /// that was read is one of those when half its blocks or more are missing there; one that was
  /// never read as a support, when its column is missing.
  private void lacking(Shape shape, BridgeComparison compared) {
    var missing = new java.util.HashSet<Position>();
    compared.missing().forEach(cell -> missing.add(cell.where()));
    var stations = new java.util.HashMap<Integer, List<Cell>>();
    shape
        .reading()
        .grid()
        .all()
        .forEach(cell ->
            stations.computeIfAbsent(cell.at().t(), station -> new ArrayList<>()).add(cell));
    var lacking = new ArrayList<Position>();
    var read = new java.util.HashSet<Position>();
    int legs = 0;
    Deck deck = shape.deck();
    for (Support support : shape.supports()) {
      for (Leg leg : support.legs()) {
        var columns = new ArrayList<Integer>(List.of(leg.o()));
        if (support.both()) {
          columns.add(deck.left() + deck.right() - leg.to());
        }
        for (int from : columns) {
          var held = new ArrayList<Position>();
          for (int station = leg.first(); station <= leg.last(); station++) {
            stations.getOrDefault(station, List.of()).stream()
                .filter(cell -> cell.at().o() >= from && cell.at().o() < from + leg.wide())
                .filter(cell -> cell.at().dy() <= leg.top())
                .forEach(cell -> held.add(cell.where()));
          }
          legs++;
          read.addAll(held);
          var gone = held.stream().filter(missing::contains).toList();
          if (!gone.isEmpty() && 2 * gone.size() >= held.size()) {
            lacking.add(gone.getFirst());
          }
        }
      }
    }
    missing.removeAll(read);
    var unread = unread(shape, missing);
    lacking.addAll(unread);
    legs += unread.size();
    if (!lacking.isEmpty()) {
      place(
          "The copy does not stand on its legs as this bridge does: "
              + lacking.size()
              + " of the "
              + legs
              + " legs "
              + (lacking.size() == 1
                  ? "is missing from the copy or stands"
                  : "are missing from the copy or stand")
              + " somewhere else in it",
          lacking);
    }
  }

  /// One block of each leg that was not read as a support: of the missing blocks that stand on the
  /// ground below the deck's surface, the columns that are side by side are one leg where one of
  /// them is high enough and reaches the deck.
  private static List<Position> unread(Shape shape, java.util.Set<Position> missing) {
    var columns = new TreeMap<At, List<Cell>>();
    for (Cell cell : shape.reading().grid().all()) {
      At at = cell.at();
      if (cell.grounded() && at.dy() < 0 && missing.contains(cell.where())) {
        columns.computeIfAbsent(new At(at.t(), at.o(), 0), of -> new ArrayList<>()).add(cell);
      }
    }
    var legs = new ArrayList<Position>();
    while (!columns.isEmpty()) {
      var leg = new ArrayList<At>(List.of(columns.firstKey()));
      var cells = new ArrayList<List<Cell>>(List.of(columns.remove(columns.firstKey())));
      for (int i = 0; i < leg.size(); i++) {
        At at = leg.get(i);
        for (At next :
            List.of(
                new At(at.t() - 1, at.o(), 0),
                new At(at.t() + 1, at.o(), 0),
                new At(at.t(), at.o() - 1, 0),
                new At(at.t(), at.o() + 1, 0))) {
          var held = columns.remove(next);
          if (held != null) {
            leg.add(next);
            cells.add(held);
          }
        }
      }
      if (cells.stream().anyMatch(column -> carries(shape, column))) {
        legs.add(cells.getFirst().getFirst().where());
      }
    }
    return legs;
  }

  /// Whether a column is high enough for a leg and something is built from its top up to the deck.
  private static boolean carries(Shape shape, List<Cell> column) {
    At top = column.stream().map(Cell::at).max(Comparator.comparingInt(At::dy)).orElseThrow();
    Grid grid = shape.reading().grid();
    return column.size() >= LEAST_LEG
        && java.util.stream.IntStream.rangeClosed(top.dy() + 1, shape.deck().soffit())
            .allMatch(up -> grid.get(top.t(), top.o(), up) != null);
  }

  private void found(Shape shape, String name, int braces) {
    var reading = shape.reading();
    Deck deck = shape.deck();
    var points = shape.points().stream().map(reading::line).toList();
    Position from = points.getFirst();
    Position to = points.getLast();
    String path =
        points.size() == 2
            ? "from " + BoxReader.written(from) + " to " + BoxReader.written(to)
            : "along path = ["
                + String.join(
                    ", ",
                    points.stream()
                        .map(at -> "[" + at.x() + ", " + at.y() + ", " + at.z() + "]")
                        .toList())
                + "]";
    lines.add(
        "Proposes the kit "
            + name
            + " and the bridge type "
            + name
            + " from the bridge that runs "
            + path
            + ", "
            + (shape.length() + 1)
            + " blocks long. A new bridge takes the type with "
            + drawn(deck)
            + " and the kit.");
    long climb = 0;
    int run = shape.length();
    for (int i = 1; i < points.size(); i++) {
      long rise = Math.abs(points.get(i).y() - points.get(i - 1).y());
      int length = shape.points().get(i) - shape.points().get(i - 1);
      if (rise * run > climb * length) {
        climb = rise;
        run = length;
      }
    }
    if (climb * STEEPEST > run) {
      lines.add(
          "The line climbs or falls "
              + climb
              + " in "
              + run
              + ", steeper than the 1 in "
              + STEEPEST
              + " that a bridge allows by itself, so a new bridge on it also writes max_grade = "
              + climb
              + "/"
              + run
              + ".");
    }
    lines.add(
        "Deck "
            + deck.width()
            + " wide, its section repeating every "
            + deck.bay()
            + (deck.parapet() > 0 ? ", with a parapet " + deck.parapet() + " high." : "."));
    lines.add(
        "Kinds of support: "
            + shape.supports().size()
            + ", members along the line: "
            + shape.members().size()
            + ", braces: "
            + braces
            + ", walls under the ends: "
            + shape.abutments().size()
            + ".");
  }

  /// What a bridge names to draw the deck: its width, or for an even one, which a bridge cannot
  /// write, the section.
  private static String drawn(Deck deck) {
    return deck.width() % 2 == 1 ? "width = " + deck.width() : "section = deck_" + deck.width();
  }

  private void compared(BridgeComparison compared) {
    int drawn = compared.found() - compared.missing().size() - compared.different().size();
    lines.add(
        "Laid again on the line it was found on, the type draws "
            + drawn
            + " of the "
            + compared.found()
            + " blocks found as they are.");
    found(
        "Missing, found blocks that the type does not draw, also those named below: ",
        compared.missing());
    counted("Added, blocks that the type draws where none was found: ", compared.added());
    if (!compared.filled().isEmpty()) {
      place(
          "Of those added, inside the supports, so that one which is hollow or has an opening is"
              + " drawn solid: "
              + compared.filled().size(),
          compared.filled());
    }
    found(
        "Different, found blocks that the type draws as another block or state: ",
        compared.different());
  }

  /// Counts found blocks, all together and by their block.
  private void found(String what, List<Cell> cells) {
    if (!cells.isEmpty()) {
      place(
          what + cells.size() + " (" + byBlock(cells) + ")",
          cells.stream().map(Cell::where).toList());
    }
  }

  private static String byBlock(List<Cell> cells) {
    var counts = new TreeMap<String, Integer>();
    cells.forEach(cell -> counts.merge(cell.block(), 1, Integer::sum));
    var named = new ArrayList<String>();
    counts.forEach((block, count) -> named.add(count + " of " + block));
    return String.join(", ", named);
  }

  private void counted(String what, List<Position> at) {
    if (!at.isEmpty()) {
      place(what + at.size(), at);
    }
  }

  /// Name every station of an inward step, giving consecutive stations as a stretch.
  private void steps(List<Integer> stations) {
    if (stations.isEmpty()) {
      return;
    }
    var stretches = new ArrayList<String>();
    for (int i = 0; i < stations.size(); i++) {
      int first = stations.get(i);
      int last = first;
      while (i + 1 < stations.size() && stations.get(i + 1) == last + 1) {
        last = stations.get(++i);
      }
      stretches.add(first == last ? Integer.toString(first) : first + " to " + last);
    }
    lines.add(
        "The parapet steps inward at "
            + (stations.size() == 1 ? "station " : "stations ")
            + String.join(", ", stretches)
            + ". The copy runs the edge straight.");
  }

  private void curved(Shape shape) {
    if (shape.reading().curved()) {
      lines.add(
          "The deck leaves its line, and Copy style reads bridges along x or z so far. Only the"
              + " stretch from "
              + BoxReader.written(shape.reading().line(0))
              + " to "
              + BoxReader.written(shape.reading().line(shape.length()))
              + " is read.");
    }
  }

  /// @param drawn the blocks of the deck that a section of the type draws as they are
  private void differing(Shape shape, List<Position> drawn, BridgeComparison compared) {
    var covered = new java.util.HashSet<>(drawn);
    if (shape.points().size() > 2) {
      // A step role can draw a different block from the ordinary section at this place.
      for (Cell cell : shape.reading().grid().all()) {
        if (compared.same(cell)) {
          covered.add(cell.where());
        }
      }
    }
    List<Position> differing =
        shape.reading().differing().stream().filter(at -> !covered.contains(at)).toList();
    if (!differing.isEmpty()) {
      place(
          "Blocks of the deck that are not the one the section has at their place: "
              + differing.size(),
          differing);
    }
  }

  private void others(Shape shape) {
    List<Cell> others = shape.others();
    if (others.isEmpty()) {
      return;
    }
    place(
        "Blocks of the supports that are not what their support is written with there, so drawn as"
            + " that: "
            + byBlock(others),
        others.stream().map(Cell::where).toList());
  }

  /// What the type draws again is copied, whatever it was taken for.
  private void aside(Shape shape, BridgeComparison compared) {
    List<Cell> aside = shape.aside().stream().filter(cell -> !compared.same(cell)).toList();
    if (!aside.isEmpty()) {
      place(
          "Blocks of what stands on the road or is paved below, taken for no part of the bridge, so"
              + " not copied: "
              + aside.size()
              + " ("
              + byBlock(aside)
              + ")",
          aside.stream().map(Cell::where).toList());
    }
  }

  /// The blocks that no rule placed, counted and named by their block.
  private void unplaced(Shape shape, BridgeComparison compared) {
    var left = new LinkedHashMap<String, List<Position>>();
    var grid = shape.reading().grid();
    grid.open().stream()
        .filter(cell -> !compared.same(cell))
        .forEach(cell ->
            left.computeIfAbsent(cell.block(), block -> new ArrayList<>()).add(cell.where()));
    left.forEach((block, at) ->
        place("Blocks of " + block + " that no rule places, so not copied: " + at.size(), at));
    if (!grid.beyond().isEmpty()) {
      place(
          "Built blocks past the ends of the bridge, so not copied: " + grid.beyond().size(),
          List.copyOf(grid.beyond()));
    }
  }

  private void data(BoxReader.Read read) {
    if (!read.data().isEmpty()) {
      counted("Blocks that can hold data, which no bridge can place, so not copied", read.data());
    }
  }

  /// The natural blocks that lie on the deck or on what stands on it, such as a road of gravel or a
  /// hedge. They are taken for ground.
  private void resting(Shape shape, BoxReader.Read read) {
    var reading = shape.reading();
    var over = Scene.<String>byPosition();
    read.resting()
        .forEach((where, block) -> {
          int[] found = reading.course().locate(where);
          int station = found == null ? -1 : found[0] - reading.first();
          if (found != null
              && station >= 0
              && station <= shape.length()
              && found[1] >= shape.deck().left()
              && found[1] <= shape.deck().right()
              && where.y() >= reading.grid().surface(station)) {
            over.put(where, block);
          }
        });
    if (!over.isEmpty()) {
      counted("Natural blocks that lie on the bridge, taken for ground, so not copied", over);
    }
  }

  private void counted(String what, java.util.NavigableMap<Position, String> blocks) {
    var counts = new TreeMap<String, Integer>();
    blocks.values().forEach(block -> counts.merge(block, 1, Integer::sum));
    var named = new ArrayList<String>();
    counts.forEach((block, count) -> named.add(count + " of " + block));
    place(
        what + ": " + blocks.size() + " (" + String.join(", ", named) + ")",
        List.copyOf(blocks.keySet()));
  }

  private void place(String what, List<Position> at) {
    var named = at.stream().limit(NAMED).map(BoxReader::written).toList();
    lines.add(what + ", for example at " + String.join(", ", named) + ".");
    Box box = Grid.around(at);
    stops.add(new Stop(what + ".", box));
  }
}
