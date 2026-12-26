package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;

/// The blocks that join loose ends of brace lines beside a host's deck. An end is loose when it
/// shares no face with the deck, with a part of the structure other than its own line, or with a
/// block or a joint of its own line that itself shares a face with the deck. That happens where it
/// reaches the deck along an edge only, or where moving it off the deck took it away from what it
/// was placed on. Such an end gets one block that shares a face with it, and one that stands over
/// no block of the deck where that will do.
///
/// Which block is taken is said in terms of the line, not of the compass, so that a structure
/// turned around gets the same blocks turned around. See `docs/types.md`.
final class LineJoins {
  private static final Position BELOW = new Position(0, -1, 0);
  private static final Position ABOVE = new Position(0, 1, 0);

  /// A loose end.
  ///
  /// @param at its block
  /// @param ahead the level step that its station faces
  /// @param across how far it is to the right of the line, negative to the left
  /// @param onward whether the middle of the structure is the way its station faces
  /// @param moved whether it was moved off a host's deck
  record Loose(Position at, Position ahead, long across, boolean onward, boolean moved) {}

  /// A block to set, for the line and the end of it that asked first for it.
  private record Join(BraceLine line, Position end) {}

  private final Frame frame;

  /// Whether a block may be taken for a join.
  private final Predicate<Position> free;

  /// Whether something other than a line sets a block.
  private final Predicate<Position> unlined;

  /// The lines that reach each block of a line or of its joints.
  private final Map<Position, List<BraceLine>> on = new HashMap<>();

  /// The lowest block of the host's deck in each of its columns, by the column's X and Z.
  private final Map<Position, Long> deck = new HashMap<>();

  private LineJoins(Frame frame, Predicate<Position> free, Predicate<Position> unlined) {
    this.frame = frame;
    this.free = free;
    this.unlined = unlined;
  }

  /// The joining blocks of the lines, each with the part that its line has at the end it joins.
  /// Where two lines ask for one block, the Engine's order between lines says which has it.
  ///
  /// @param lines every line of the braces, in the order of `braces`
  /// @param free whether a block is one that nothing sets and that may be set
  /// @param unlined whether something other than a line sets a block
  static List<SolvedCell> of(
      Frame frame, List<BraceLine> lines, Predicate<Position> free, Predicate<Position> unlined) {
    return new LineJoins(frame, free, unlined).cells(lines);
  }

  private List<SolvedCell> cells(List<BraceLine> lines) {
    for (Position at : frame.hostDeck) {
      deck.merge(column(at), at.y(), Math::min);
    }
    for (BraceLine line : lines) {
      for (Position at : taken(line)) {
        on.computeIfAbsent(at, _ -> new ArrayList<>()).add(line);
      }
    }
    var joins = new LinkedHashMap<Position, Join>();
    for (BraceLine line : lines) {
      for (BraceLine.End end : List.of(line.from(), line.to())) {
        if (loose(line, end.at())) {
          choose(loose(end), free, frame.hostDeck::contains, at -> part(at, line), this::overDeck)
              .ifPresent(at ->
                  joins.merge(
                      at,
                      new Join(line, end.at()),
                      (held, next) -> held.line().row() == next.line().row() ? next : held));
        }
      }
    }
    var cells = new ArrayList<SolvedCell>();
    joins.forEach((at, join) ->
        cells.add(
            new SolvedCell(
                at, null, LineBlocks.lower(frame, List.of(join.line())).get(join.end()))));
    return cells;
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  /// Whether a block stands over a block of the host's deck in its own column, where what runs on
  /// the deck goes.
  private boolean overDeck(Position at) {
    Long lowest = deck.get(column(at));
    return lowest != null && at.y() > lowest;
  }

  /// The blocks of a line and of its joints.
  private static List<Position> taken(BraceLine line) {
    var taken = new ArrayList<>(line.blocks());
    taken.addAll(line.jointBlocks());
    return taken;
  }

  private boolean loose(BraceLine line, Position end) {
    Set<Position> own = new HashSet<>(taken(line));
    return !unlined.test(end)
        && Closing.beside(end).stream()
            .noneMatch(next ->
                frame.hostDeck.contains(next)
                    || part(next, line)
                    || own.contains(next) && onDeck(next));
  }

  private boolean onDeck(Position at) {
    return Closing.beside(at).stream().anyMatch(frame.hostDeck::contains);
  }

  /// Whether the structure sets a block by something other than one line and its joints.
  private boolean part(Position at, BraceLine line) {
    if (unlined.test(at)) {
      return true;
    }
    List<BraceLine> there = on.getOrDefault(at, List.of());
    return !there.isEmpty() && !there.contains(line);
  }

  private Loose loose(BraceLine.End end) {
    Position ahead = Walk.step(frame.walk.station(end.station()).facing());
    boolean onward = onward(end.station(), frame.first, frame.last());
    return new Loose(end.at(), ahead, end.across(), onward, end.moved());
  }

  /// Whether the middle of a structure is the way a station faces, as it does at the middle itself.
  static boolean onward(int station, int first, int last) {
    return 2 * (station - first) <= last - first;
  }

  /// The block that joins an end. The free blocks beside it that stand over no block of the deck
  /// are looked at first, and those over the deck only when they give none.
  static Optional<Position> choose(
      Loose end,
      Predicate<Position> free,
      Predicate<Position> deck,
      Predicate<Position> part,
      Predicate<Position> over) {
    List<Position> open = around(end).stream().filter(free).toList();
    return first(open.stream().filter(over.negate()).toList(), end, deck, part)
        .or(() -> first(open.stream().filter(over).toList(), end, deck, part));
  }

  /// Of some blocks beside an end, in their order, the first that also shares a face with the deck.
  /// An end that was moved off the deck and has none takes the first that shares a face with
  /// another part.
  private static Optional<Position> first(
      List<Position> open, Loose end, Predicate<Position> deck, Predicate<Position> part) {
    Optional<Position> onDeck =
        open.stream().filter(at -> Closing.beside(at).stream().anyMatch(deck)).findFirst();
    if (onDeck.isPresent() || !end.moved()) {
      return onDeck;
    }
    return open.stream().filter(at -> Closing.beside(at).stream().anyMatch(part)).findFirst();
  }

  /// The six blocks that share a face with an end, in the order they are taken: toward the line,
  /// toward the middle of the structure, away from the middle, away from the line, below, above. An
  /// end on the line has nothing toward it or away from it, and takes right before left after the
  /// two along the line.
  private static List<Position> around(Loose end) {
    Position ahead = end.ahead();
    var right = new Position(-ahead.z(), 0, ahead.x());
    Position middle = end.onward() ? ahead : back(ahead);
    var steps = new ArrayList<Position>(List.of(middle, back(middle)));
    if (end.across() == 0) {
      steps.add(right);
      steps.add(back(right));
    } else {
      Position inward = end.across() > 0 ? back(right) : right;
      steps.addFirst(inward);
      steps.add(back(inward));
    }
    steps.add(BELOW);
    steps.add(ABOVE);
    return steps.stream()
        .map(step ->
            new Position(end.at().x() + step.x(), end.at().y() + step.y(), end.at().z() + step.z()))
        .toList();
  }

  private static Position back(Position step) {
    return new Position(-step.x(), -step.y(), -step.z());
  }
}
