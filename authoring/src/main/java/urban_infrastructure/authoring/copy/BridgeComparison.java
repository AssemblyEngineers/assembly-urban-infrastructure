package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.BridgeTrial;

/// What a new bridge of the proposed type draws on the line where the bridge was found, block for
/// block beside what was found there.
///
/// @param found the blocks found between the ends of the line
/// @param missing the found blocks where the type draws nothing
/// @param added the places where the type draws a block and none was found
/// @param different the found blocks where the type draws another block or other states
/// @param filled those of the added places that are inside a support
/// @param drawn what the type draws, by the place in the world
record BridgeComparison(
    int found,
    List<Cell> missing,
    List<Position> added,
    List<Cell> different,
    List<Position> filled,
    Map<Position, BridgeTrial.Laid> drawn) {
  /// The checks of which a person can do nothing but leave the part out.
  private static final List<String> UNHELPED =
      List.of("deck_is_continuous", "guides_are_continuous", "nothing_floats");

  /// Whether the type draws a found block as it is.
  boolean same(Cell cell) {
    BridgeTrial.Laid laid = drawn.get(cell.where());
    return laid != null && same(cell, laid);
  }

  /// Builds the proposal on the found line and compares it, or stops where no bridge of the type
  /// can be built there.
  ///
  /// @param read what was read of the boxes
  /// @throws Unreadable when the type is refused, its supports cannot stand or the finished cells
  ///   fail the check of a bridge, with the reason and what in the bridge it comes from
  static BridgeComparison of(
      Shape shape, String name, BridgeProposal.Text text, BoxReader.Read read) {
    var line = new Frame(shape);
    var grid = shape.reading().grid();
    var corners =
        shape.points().stream()
            .map(station -> new Position(station, grid.surface(station), 0))
            .toList();
    var surface =
        java.util.stream.IntStream.rangeClosed(0, shape.length())
            .map(grid::surface)
            .boxed()
            .toList();
    BridgeTrial.Result result =
        BridgeTrial.run(
            new BridgeTrial.Proposal(
                new Name(name),
                text.type(),
                text.trial(),
                new Name("deck_" + shape.deck().width()),
                corners,
                surface,
                line.terrain(read)));
    if (result.reason().isPresent()) {
      boolean unheld = shape.supports().isEmpty() && shape.abutments().isEmpty();
      throw unheld && result.reason().orElseThrow().contains("nothing_floats")
          ? unheld(line, read)
          : refused(line, text, result, read);
    }
    return compare(line, result.cells());
  }

  private static BridgeComparison compare(Frame line, Map<Position, BridgeTrial.Laid> drawn) {
    var missing = new ArrayList<Cell>();
    var different = new ArrayList<Cell>();
    var seen = new java.util.HashSet<Position>();
    int found = 0;
    for (Cell cell : line.shape().reading().grid().all()) {
      Position at = line.trial(cell.at());
      found++;
      seen.add(at);
      BridgeTrial.Laid laid = drawn.get(at);
      if (laid == null) {
        missing.add(cell);
      } else if (!same(cell, laid)) {
        different.add(cell);
      }
    }
    var added = new ArrayList<Position>();
    var filled = new ArrayList<Position>();
    for (Position at : drawn.keySet()) {
      if (!seen.contains(at)) {
        added.add(line.world(at));
        if (line.inSupport(at)) {
          filled.add(line.world(at));
        }
      }
    }
    var world = Scene.<BridgeTrial.Laid>byPosition();
    drawn.forEach((at, laid) -> world.put(line.world(at), laid));
    return new BridgeComparison(found, missing, added, different, filled, world);
  }

  private static boolean same(Cell cell, BridgeTrial.Laid laid) {
    return switch (laid.way()) {
      case SECTION -> Turned.written(laid.state()).equals(Turned.written(cell.state()));
      // The Engine turns the block of a sloped line to the way it climbs.
      case BRACE -> laid.state().block().equals(cell.block());
      case WRITTEN -> Turned.written(laid.state()).equals(Turned.written(cell.kept()));
    };
  }

  /// The stop for a deck under which nothing is read that could hold it. Logs and other natural
  /// blocks that stand there are named, since they are taken for ground.
  private static Unreadable unheld(Frame line, BoxReader.Read read) {
    var reason =
        new StringBuilder(
            "Nothing holds this deck: no support, wall or ground under it is read, so no bridge of"
                + " it would stand.");
    var grid = line.shape().reading().grid();
    Deck deck = line.shape().deck();
    var counts = new java.util.TreeMap<String, Integer>();
    var at = new ArrayList<Position>();
    read.growth()
        .forEach((where, block) -> {
          int[] found = line.shape().reading().course().locate(where);
          int station = found == null ? -1 : found[0] - line.shape().reading().first();
          if (found != null
              && station >= 0
              && station <= grid.length()
              && found[1] >= deck.left()
              && found[1] <= deck.right()
              && where.y() < grid.surface(station)) {
            counts.merge(block, 1, Integer::sum);
            at.add(where);
          }
        });
    if (!at.isEmpty()) {
      var named = new ArrayList<String>();
      counts.forEach((block, count) -> named.add(count + " of " + block));
      reason
          .append(" Natural blocks stand under it, which are taken for ground and are not copied: ")
          .append(String.join(", ", named))
          .append(", the first at ")
          .append(BoxReader.written(at.getFirst()))
          .append(". Build the supports of blocks that do not grow.");
    }
    reason.append(read.hints());
    var whole = new ArrayList<Position>();
    grid.all().forEach(cell -> whole.add(cell.where()));
    return new Unreadable(reason.toString(), Grid.around(at.isEmpty() ? whole : at));
  }

  /// The stop where the deck has holes that blocks which can hold data left, or nothing.
  private static String holes(Frame line, BoxReader.Read read) {
    var grid = line.shape().reading().grid();
    Deck deck = line.shape().deck();
    var within = Scene.<String>byPosition();
    read.data()
        .forEach((where, block) -> {
          int[] found = line.shape().reading().course().locate(where);
          int station = found == null ? -1 : found[0] - line.shape().reading().first();
          if (found != null
              && station >= 0
              && station <= grid.length()
              && found[1] >= deck.left()
              && found[1] <= deck.right()
              && where.y() == grid.surface(station)) {
            within.put(where, block);
          }
        });
    return within.isEmpty()
        ? ""
        : "The deck has holes where blocks that can hold data stand, which no bridge can place: "
            + BoxReader.Read.named(within)
            + ". Build the deck of other blocks there. ";
  }

  private static Unreadable refused(
      Frame line, BridgeProposal.Text text, BridgeTrial.Result result, BoxReader.Read read) {
    String holes = holes(line, read);
    var reason = new StringBuilder(holes);
    reason.append("The bridge was read, but no type from it can be built: ");
    reason.append(result.reason().orElseThrow());
    var advice = new StringBuilder();
    if (holes.isEmpty()
        && UNHELPED.stream()
            .anyMatch(row -> result.reason().orElseThrow().contains("the check " + row))) {
      advice.append(
          " Copy style can't read this part. Take it out of the box, or draw it by hand.");
    }
    // Where the blocks that can hold data are the reason, they are not named twice.
    advice.append(holes.isEmpty() ? read.hints() : read.floorHint());
    result
        .member()
        .filter(member -> result.record() >= 0)
        .ifPresent(member ->
            reason
                .append(" That record is ")
                .append(text.record(member, result.record()))
                .append(", read from what was found."));
    var cells = line.shape().reading().grid().all();
    var at = result.at().stream().map(line::world).toList();
    if (!at.isEmpty()) {
      var blocks = new java.util.TreeSet<String>();
      for (Cell cell : cells) {
        if (result.at().contains(line.trial(cell.at()))) {
          blocks.add(cell.block());
        }
      }
      reason.append(" It is at ").append(BoxReader.written(at.getFirst()));
      reason.append(blocks.isEmpty() ? "." : ", of " + String.join(", ", blocks) + ".");
      return new Unreadable(reason.append(advice).toString(), Grid.around(at));
    }
    var whole = new ArrayList<Position>();
    cells.forEach(cell -> whole.add(cell.where()));
    return new Unreadable(reason.append(advice).toString(), Grid.around(whole));
  }

  /// The way between the coordinates of a trial, which run along the line, and the world.
  private record Frame(Shape shape) {
    /// Where a place of the line lies in the trial.
    Position trial(At at) {
      return new Position(at.t(), shape.reading().grid().surface(at.t()) + at.dy(), at.o());
    }

    /// Where a place of the trial lies in the world.
    Position world(Position at) {
      int station = Math.toIntExact(Math.max(0, Math.min(at.x(), shape.length())));
      Position centre = shape.reading().line(station);
      long beyond = at.x() - station;
      return shape.reading().course().eastward()
          ? new Position(centre.x() + beyond, at.y(), centre.z() + at.z())
          : new Position(centre.x() - at.z(), at.y(), centre.z() + beyond);
    }

    /// Whether a place of the trial is within the columns and stations of a leg, under its top.
    boolean inSupport(Position at) {
      var grid = shape.reading().grid();
      if (at.x() < 0 || at.x() > grid.length()) {
        return false;
      }
      long height = at.y() - grid.surface(Math.toIntExact(at.x()));
      return shape.supports().stream()
          .flatMap(support -> support.legs().stream())
          .anyMatch(leg ->
              at.x() >= leg.first()
                  && at.x() <= leg.last()
                  && at.z() >= leg.o()
                  && at.z() <= leg.to()
                  && height <= leg.top());
    }

    BridgeTrial.Terrain terrain(BoxReader.Read read) {
      return new BridgeTrial.Terrain() {
        @Override
        public Optional<String> ground(Position at) {
          Position where = world(at);
          Ground there = read.scene().world().apply(where);
          return there == Ground.ROCK || there == Ground.SOIL
              ? Optional.of(read.world().apply(where))
              : Optional.empty();
        }

        @Override
        public boolean rock(String block) {
          return read.rock().test(block);
        }
      };
    }
  }
}
