package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// The records of a type's braces.
final class TypeBraces {
  private final Deck deck;
  private final Guides guides;
  private final TypeSupports supports;
  private final KitText kit;
  private final Set<String> records = new LinkedHashSet<>();

  private final int clear;

  /// @param clear the clear blocks over the deck that the type keeps
  TypeBraces(Deck deck, Guides guides, TypeSupports supports, KitText kit, int clear) {
    this.clear = clear;
    this.deck = deck;
    this.guides = guides;
    this.supports = supports;
    this.kit = kit;
  }

  /// The records, each once: a line and its mirror image are one record on guides with a leg on
  /// each side.
  List<String> records() {
    return List.copyOf(records);
  }

  private record End(String name, int across, int up) {}

  /// Adds the records of a brace: one for each record of the support that it is on.
  void add(Bracing bracing) {
    var ends = bracing.ends();
    int copies = Math.max(copies(ends.from()), copies(ends.to()));
    for (int copy = 0; copy < copies; copy++) {
      End from = end(ends.from(), ends.fromColumn(), ends.fromUp(), bracing.role(), copy);
      End to = end(ends.to(), ends.toColumn(), ends.toUp(), bracing.role(), copy);
      int first = side(ends.from(), from, ends.fromColumn());
      int last = side(ends.to(), to, ends.toColumn());
      add(bracing, toward(from, first, last), toward(to, last, first), first != 0 && last != 0);
    }
  }

  /// The side that an end is on, -1 to the left and 1 to the right, or 0 where what it is on stands
  /// on the center line, which a record has once.
  private int side(Anchor anchor, End end, int column) {
    // An end that is not on a support is on a guide, and has its name.
    boolean centered =
        anchor instanceof Anchor.OnSupport on
            ? supports.centered(on.support())
            : requireNonNull(guides.get(end.name())).side().equals("center");
    return centered ? 0 : Integer.signum(2 * column - deck.left() - deck.right());
  }

  /// A bridge moves an end on the center line across toward the side of the other end, so that for
  /// a line to the left the move is written the other way round. The same record then holds the
  /// line on each side.
  private static End toward(End end, int side, int other) {
    return side == 0 && other < 0 ? new End(end.name(), -end.across(), end.up()) : end;
  }

  private int copies(Anchor anchor) {
    return anchor instanceof Anchor.OnSupport on ? supports.names(on.support()).size() : 1;
  }

  private void add(Bracing bracing, End from, End to, boolean sided) {
    var ends = bracing.ends();
    var fields = new ArrayList<String>();
    String brace = kit.brace(bracing.role(), bracing.lines());
    fields.add("brace = " + brace);
    if (bracing.joint() != null) {
      fields.add("joint = " + kit.joint(brace, bracing.joint()));
    }
    add(fields, "from", from);
    add(fields, "to", to);
    if (sided && opposite(ends, from, to)) {
      fields.add("to_side = opposite");
    }
    places(fields, bracing.places());
    if (!ends.where().equals("any")) {
      fields.add("where = " + ends.where());
    }
    // A line across between two members that climb would cross the road where they are low. It is
    // left out there, as the found one stops short of the road.
    if (bracing.role().equals("crossbeam") && ends.from() instanceof Anchor.OnMember) {
      fields.add("clear_over_deck = " + clear);
    }
    records.add("{ " + String.join(" ", fields) + " }");
  }

  private static void add(List<String> fields, String word, End end) {
    fields.add(word + " = " + end.name());
    if (end.across() != 0) {
      fields.add(word + "_across = " + end.across());
    }
    if (end.up() != 0) {
      fields.add(word + "_up = " + end.up());
    }
  }

  /// An end of a line across is at the outermost column of what it is on, which the line reaches
  /// through. Any other end is in the column it was seen in.
  private End end(Anchor anchor, int column, int up, String role, int copy) {
    boolean across = role.equals("crossbeam");
    return switch (anchor) {
      case Anchor.OnSupport on -> {
        List<String> names = supports.names(on.support());
        yield new End(names.get(Math.min(copy, names.size() - 1)), 0, up);
      }
      case Anchor.OnMember on -> {
        String name = guides.member(on.member());
        yield new End(name, across ? 0 : guides.outward(name, column), up);
      }
      case Anchor.OnDeck on -> {
        String name = guides.deck(on.column(), on.height());
        yield new End(name, guides.outward(name, column), up);
      }
    };
  }

  /// Whether a line runs from one side of a record to its other side: its ends lie on the two sides
  /// of the line, and the far end is on a guide with a place on each side, or on the other leg of
  /// the support that it starts on.
  private boolean opposite(Bracing.Ends ends, End from, End to) {
    int middle = deck.left() + deck.right();
    if (2 * ends.fromColumn() >= middle || 2 * ends.toColumn() <= middle) {
      return false;
    }
    var guide = guides.get(to.name());
    return guide == null ? from.name().equals(to.name()) : guide.side().equals("both");
  }

  private static void places(List<String> fields, Bracing.Places places) {
    switch (places) {
      case Bracing.Places.Spaced spaced -> {
        fields.add("every = " + spaced.every());
        if (spaced.fixed()) {
          fields.add("spacing = fixed");
        }
        if (spaced.start() != 0) {
          fields.add("start = " + spaced.start());
        }
        if (!spaced.step().isZero()) {
          fields.add("step = " + spaced.step().written());
        }
      }
      case Bracing.Places.Once once -> {
        fields.add("at = " + once.at().written());
        if (!once.reach().isZero()) {
          fields.add("reach = " + once.reach().written());
        }
      }
      case Bracing.Places.Along along -> {}
    }
  }
}
