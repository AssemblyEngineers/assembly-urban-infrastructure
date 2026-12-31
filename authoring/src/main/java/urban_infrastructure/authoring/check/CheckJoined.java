package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.faces;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.Position;

/// The rows about the members that a layout says it joined. They judge the finished cells: a block
/// is there when the structure sets it or it is a block of the carried deck.
final class CheckJoined {
  private CheckJoined() {}

  /// The fixed supports that are on no bearing. One with blocks has all of them there and each of
  /// its columns reaches bearing. A block beside a column that is another part's, or a cap's or a
  /// step's, is held by that part, and what holds caps and steps is asked about on its own. One
  /// without blocks rests on bearing at the height of its top, under all of its columns. One that
  /// may end in the air is not held to it.
  static Set<Position> unfounded(CheckCells cells) {
    var unfounded = new TreeSet<Position>();
    var listed = new HashMap<Position, Integer>();
    cells
        .members()
        .supports()
        .forEach(support -> support.cells().forEach(at -> listed.merge(at, 1, Integer::sum)));
    for (CheckMembers.Support support : cells.members().supports()) {
      if (!support.fixed() || support.bearing() == CheckMembers.Bearing.NONE) {
        continue;
      }
      if (support.cells().isEmpty()) {
        if (support.heads().isEmpty()) {
          unfounded.add(support.at());
        }
        // Rock that the structure sets a cell in still holds what is over it.
        support.heads().stream()
            .filter(at -> !CheckSupports.deep(cells, at, support.bearing()))
            .forEach(unfounded::add);
        continue;
      }
      for (Position at : support.cells()) {
        boolean held =
            !support.column().contains(at)
                && (listed.getOrDefault(at, 0) > 1 || another(cells, support, at));
        if (!cells.whole(at)
            || !held
                && !support.cells().contains(CheckCells.up(at, -1))
                && !CheckSupports.grounded(cells, at, support.bearing())) {
          unfounded.add(at);
        }
      }
    }
    return unfounded;
  }

  /// Whether the cell at a place is no column or footing of the entry that a support is of.
  private static boolean another(CheckCells cells, CheckMembers.Support support, Position at) {
    int rank = CheckCells.rank(support.entry());
    return cells.support(at).map(of -> of.cap() || of.rank() != rank).orElse(true);
  }

  /// The built guides that are broken: the blocks that are missing, those of every piece of a run
  /// but its largest, and those of each thing that a run does not reach.
  static Set<Position> brokenGuides(CheckCells cells) {
    var broken = new TreeSet<Position>();
    Predicate<Position> met = met(cells);
    for (CheckMembers.Guide guide : cells.members().guides()) {
      var there = new HashSet<Position>();
      for (Position at : guide.cells()) {
        if (cells.whole(at)) {
          there.add(at);
        } else {
          broken.add(at);
        }
      }
      broken.addAll(loosePieces(there));
      // A run may pass beside what holds it, as a cable does a tower on a slant, where a guide
      // that it carries on into touches both.
      var through = new HashSet<>(there);
      for (Set<Position> partner : guide.partners()) {
        if (partner.stream().anyMatch(at -> cells.whole(at) && touches(there, at))) {
          partner.stream().filter(cells::whole).forEach(through::add);
        }
      }
      for (Set<Position> thing : guide.meets()) {
        Set<Position> by = guide.partners().contains(thing) ? there : through;
        if (thing.stream().noneMatch(at -> met.test(at) && touches(by, at))) {
          broken.addAll(thing);
        }
      }
    }
    return broken;
  }

  /// What a guide meets: a block that is there, or the ground that a column of a support bears on.
  private static Predicate<Position> met(CheckCells cells) {
    var rock = new HashSet<Position>();
    var ground = new HashSet<Position>();
    for (CheckMembers.Support support : cells.members().supports()) {
      var columns = support.bearing() == CheckMembers.Bearing.ROCK ? rock : ground;
      support.column().forEach(at -> columns.add(column(at)));
      support.heads().forEach(at -> columns.add(column(at)));
    }
    return at ->
        cells.whole(at)
            || rock.contains(column(at)) && CheckSupports.deep(cells, at, CheckMembers.Bearing.ROCK)
            || ground.contains(column(at))
                && CheckSupports.deep(cells, at, CheckMembers.Bearing.GROUND);
  }

  /// The brace lines that are not whole or do not reach both the things they join: the blocks that
  /// are missing and each end that reaches nothing. A line between two guides that are not built,
  /// as a beam under a deck is, has no thing at either end and only has to touch something.
  static Set<Position> brokenBraces(CheckCells cells) {
    var broken = new TreeSet<Position>();
    for (CheckMembers.Brace brace : cells.members().braces()) {
      brace.blocks().stream().filter(at -> !cells.whole(at)).forEach(broken::add);
      var own = new HashSet<>(brace.blocks());
      Position first = brace.blocks().getFirst();
      Position last = brace.blocks().getLast();
      if (brace.first().isEmpty() && brace.last().isEmpty()) {
        if (brace.blocks().stream().noneMatch(at -> reaches(cells, own, at, Set.of()))) {
          broken.addAll(brace.blocks());
        }
        continue;
      }
      if (!reaches(cells, own, first, brace.first())) {
        broken.add(first);
      }
      if (!reaches(cells, own, last, brace.last())) {
        broken.add(last);
      }
    }
    return broken;
  }

  /// The blocks of the guides, braces and supports beside the deck that stand over it, where what
  /// runs on the deck goes. The outermost columns of the deck do not count: on a bend the column
  /// beside the deck and the one at its edge are at places the same block. A block is in the way up
  /// to the clear height of the type above the deck, and a brace and its joint up to that of their
  /// record where it writes one. A stay or a hanger may pass higher.
  static Set<Position> overDeck(CheckCells cells) {
    var tops = new HashMap<Position, Long>();
    for (Position at : cells.deck()) {
      tops.merge(column(at), at.y(), Math::max);
    }
    long clear = cells.members().asked().clearOverDeck();
    var over = new TreeSet<Position>();
    for (CheckMembers.Guide guide : cells.members().guides()) {
      if (guide.beside()) {
        Map<Position, Long> floors = floors(guide);
        Predicate<Position> own =
            at -> cells.set().containsKey(at) && at.y() < floors.getOrDefault(at, Long.MAX_VALUE);
        over(tops, guide.cells(), clear, own, over);
      }
    }
    for (CheckMembers.Brace brace : cells.members().braces()) {
      if (brace.beside()) {
        long own = brace.clearOverDeck().orElse(clear);
        over(tops, brace.blocks(), own, cells::braced, over);
        over(tops, brace.joints(), own, cells::braced, over);
      }
    }
    for (CheckMembers.Support support : cells.members().supports()) {
      if (support.beside()) {
        // Where the ground took a footing, what is set in its place is not the support's.
        over(tops, support.cells(), clear, at -> cells.support(at).isPresent(), over);
      }
    }
    return over;
  }

  /// For each block of a guide that may stand over the deck although the guide is beside it, the
  /// height it may stand over it from: that of the guide where it is over the deck, so that nothing
  /// which joins it to the places beside comes down into what runs on the deck.
  private static Map<Position, Long> floors(CheckMembers.Guide guide) {
    var floors = new HashMap<Position, Long>();
    for (CheckMembers.Crossing crossing : guide.crossings()) {
      long floor = crossing.stands().stream().mapToLong(Position::y).min().orElse(Long.MAX_VALUE);
      crossing.cells().forEach(at -> floors.merge(at, floor, Math::min));
    }
    return floors;
  }

  /// Adds what stands over an inner column of the deck, at most `height` blocks above its top.
  private static void over(
      Map<Position, Long> tops,
      Collection<Position> of,
      long height,
      Predicate<Position> own,
      Set<Position> over) {
    for (Position at : of) {
      Position column = column(at);
      Long top = tops.get(column);
      if (top != null
          && at.y() > top
          && at.y() - top <= height
          && own.test(at)
          && inside(tops, column)) {
        over.add(at);
      }
    }
  }

  /// Whether the deck goes on to every side of a column of it.
  private static boolean inside(Map<Position, Long> tops, Position column) {
    return faces(column).stream().filter(next -> next.y() == 0).allMatch(tops::containsKey);
  }

  /// The blocks that the columns of two fixed supports of different parts both take although there
  /// is a station of the line between them, as the inner legs of a sharp bend can. Supports of one
  /// part merge. Footings may meet, and so may two supports at neighboring stations, which stand
  /// against each other on a straight line too.
  static Set<Position> overlapping(CheckCells cells) {
    var taken = new HashMap<Position, List<CheckMembers.Support>>();
    var shared = new TreeSet<Position>();
    for (CheckMembers.Support support : cells.members().supports()) {
      for (Position at : support.fixed() ? support.column() : Set.<Position>of()) {
        List<CheckMembers.Support> others = taken.computeIfAbsent(at, _ -> new ArrayList<>(1));
        if (others.stream().anyMatch(other -> !merge(other, support) && apart(other, support))) {
          shared.add(at);
        }
        others.add(support);
      }
    }
    return shared;
  }

  /// Whether two supports are built of one part, so that a block both take is one and the same.
  private static boolean merge(CheckMembers.Support one, CheckMembers.Support other) {
    return !one.part().isEmpty() && one.part().equals(other.part());
  }

  /// Whether there is a station that neither support covers between the two.
  private static boolean apart(CheckMembers.Support one, CheckMembers.Support other) {
    return one.lastStation() + 1 < other.firstStation()
        || other.lastStation() + 1 < one.firstStation();
  }

  private static boolean reaches(
      CheckCells cells, Set<Position> line, Position end, Set<Position> thing) {
    if (thing.contains(end)) {
      return true;
    }
    return meeting(end).stream()
        .anyMatch(next ->
            cells.whole(next) && (thing.isEmpty() ? !line.contains(next) : thing.contains(next)));
  }

  /// The blocks that share a face with one, and those at its corners on the same level, which is
  /// how the columns of a line on a slant meet.
  private static List<Position> meeting(Position at) {
    var meeting = new ArrayList<>(faces(at));
    for (int x = -1; x <= 1; x += 2) {
      for (int z = -1; z <= 1; z += 2) {
        meeting.add(new Position(at.x() + x, at.y(), at.z() + z));
      }
    }
    return meeting;
  }

  private static boolean touches(Set<Position> cells, Position at) {
    return cells.contains(at) || faces(at).stream().anyMatch(cells::contains);
  }

  private static List<Position> loosePieces(Set<Position> cells) {
    var pieces = new ArrayList<List<Position>>();
    var seen = new HashSet<Position>();
    for (Position start : new TreeSet<>(cells)) {
      if (!seen.add(start)) {
        continue;
      }
      var piece = new ArrayList<Position>(List.of(start));
      for (int i = 0; i < piece.size(); i++) {
        for (Position next : faces(piece.get(i))) {
          if (cells.contains(next) && seen.add(next)) {
            piece.add(next);
          }
        }
      }
      pieces.add(piece);
    }
    if (pieces.size() < 2) {
      return List.of();
    }
    List<Position> largest =
        pieces.stream()
            .max((one, other) -> Integer.compare(one.size(), other.size()))
            .orElseThrow();
    return pieces.stream().filter(piece -> piece != largest).flatMap(List::stream).toList();
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }
}
