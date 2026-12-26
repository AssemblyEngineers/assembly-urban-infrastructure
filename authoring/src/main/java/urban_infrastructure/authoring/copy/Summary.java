package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// What a survey says of what it found and of what it is unsure of, a line each.
final class Summary {
  /// The most places that a line names.
  private static final int NAMED = 3;

  private final List<String> lines = new ArrayList<>();
  private final List<Stop> stops = new ArrayList<>();

  private Summary() {}

  /// The lines and the places of a proposal.
  record Written(String text, List<Stop> stops) {}

  static Written of(Shape shape, String name, List<String> notes) {
    var summary = new Summary();
    summary.found(shape, name);
    notes.stream().distinct().forEach(summary.lines::add);
    summary.curved(shape);
    summary.differing(shape);
    summary.unplaced(shape);
    return new Written(String.join("\n", summary.lines), summary.stops);
  }

  private void found(Shape shape, String name) {
    var reading = shape.reading();
    Deck deck = shape.deck();
    Position from = reading.line(0);
    Position to = reading.line(shape.length());
    lines.add(
        "Proposes the kit "
            + name
            + " and the bridge type "
            + name
            + " from the bridge that runs from "
            + BoxReader.written(from)
            + " to "
            + BoxReader.written(to)
            + ", "
            + (shape.length() + 1)
            + " blocks long. A new bridge takes the type with width = "
            + deck.width()
            + " and the kit.");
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
            + shape.braces().size()
            + ", walls under the ends: "
            + shape.abutments().size()
            + ".");
  }

  private void curved(Shape shape) {
    if (shape.reading().curved()) {
      lines.add(
          "The deck bends. Only its longest straight stretch is read, from "
              + BoxReader.written(shape.reading().line(0))
              + " to "
              + BoxReader.written(shape.reading().line(shape.length()))
              + ". A new bridge takes any line.");
    }
  }

  private void differing(Shape shape) {
    List<Position> differing = shape.reading().differing();
    if (!differing.isEmpty()) {
      place(
          "Blocks of the deck that are not the one the section has at their place: "
              + differing.size(),
          differing);
    }
  }

  /// The blocks that no rule placed, counted and named by their block.
  private void unplaced(Shape shape) {
    var left = new LinkedHashMap<String, List<Position>>();
    var grid = shape.reading().grid();
    grid.open()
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

  private void place(String what, List<Position> at) {
    var named = at.stream().limit(NAMED).map(BoxReader::written).toList();
    lines.add(what + ", for example at " + String.join(", ", named) + ".");
    Box box = Grid.around(at);
    stops.add(new Stop(what + ".", box));
  }
}
