package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/// The guides of a type: one for each member, or for two that mirror each other, and one for each
/// line of the deck that only a brace, a slot or a section needs.
final class Guides {
  private final Deck deck;
  private final long length;
  private final Roles roles;

  /// The records by name, in the order they are written.
  private final Map<String, Guide> guides = new LinkedHashMap<>();

  private final Map<Integer, String> members = new LinkedHashMap<>();
  private final List<String> points = new ArrayList<>();

  /// One record.
  ///
  /// @param side `center`, `left`, `right` or `both`
  /// @param across the offset of its column as the record writes it
  /// @param fields the other fields, as written
  record Guide(String side, int across, List<String> fields) {}

  Guides(Deck deck, long length, Roles roles) {
    this.deck = deck;
    this.length = length;
    this.roles = roles;
  }

  /// The guide of a member.
  String member(int member) {
    return requireNonNull(members.get(member));
  }

  List<String> points() {
    return points;
  }

  /// The records as a type writes them.
  List<String> written() {
    var written = new ArrayList<String>();
    guides.forEach((name, guide) -> {
      var fields = new ArrayList<String>();
      fields.add("name = " + name);
      if (!guide.side().equals("center")) {
        fields.add("side = " + guide.side());
      }
      if (guide.across() != 0) {
        fields.add("across = " + guide.across());
      }
      fields.addAll(guide.fields());
      written.add("{ " + String.join(" ", fields) + " }");
    });
    return written;
  }

  /// Names a guide for every member, the ones that mirror each other under one.
  void members(List<Member> found) {
    boolean cables = found.stream().anyMatch(member -> shape(member).equals("cable"));
    for (int i = 0; i < found.size(); i++) {
      if (members.containsKey(i)) {
        continue;
      }
      Member member = found.get(i);
      int other = mirrored(found, i);
      Member left = other >= 0 && found.get(other).o() < member.o() ? found.get(other) : member;
      String name = add(left, other >= 0, cables);
      members.put(i, name);
      if (other >= 0) {
        members.put(other, name);
      }
    }
  }

  private int mirrored(List<Member> found, int i) {
    Member member = found.get(i);
    for (int k = i + 1; k < found.size(); k++) {
      Member other = found.get(k);
      if (!members.containsKey(k)
          && other.state().equals(member.state())
          && other.o() == deck.left() + deck.right() - member.to()
          && other.wide() == member.wide()
          && other.deep() == member.deep()
          && other.first() == member.first()
          && Arrays.equals(other.top(), member.top())) {
        return k;
      }
    }
    return -1;
  }

  /// The word for what a member is, by its heights.
  private String shape(Member member) {
    int[] top = member.top();
    int first = top[0];
    int last = top[top.length - 1];
    int middle = top[(top.length - 1) / 2];
    if (member.level()) {
      return first > Math.max(1, deck.parapet()) ? "chord" : "beam";
    }
    if (middle > Math.max(first, last) + 1) {
      return "rib";
    }
    return middle < Math.min(first, last) - 1 ? "cable" : "stay";
  }

  private String add(Member member, boolean both, boolean cables) {
    String shape = shape(member);
    String word = shape.equals("beam") ? "girder" : shape;
    if (shape.equals("stay")) {
      word = member.first() == 0 ? "stay_start" : member.last() == length ? "stay_end" : "stay";
    }
    String role =
        roles.of(shape.equals("stay") ? cables ? "cable" : "chord" : shape, member.state());
    int base = member.highest() < deck.soffit() ? deck.soffit() : 0;
    int[] top = member.top();
    Profile profile = Profile.of(top, base, length);
    var fields = new ArrayList<String>();
    if (base != 0) {
      fields.add("base = soffit");
    }
    if (member.first() != 0) {
      fields.add("from = " + new Fraction(member.first(), length).written());
    }
    if (member.last() != length) {
      fields.add("to = " + new Fraction(member.last(), length).written());
    }
    fields.addAll(profile.fields());
    if (member.wide() != 1) {
      fields.add("wide = " + member.wide());
    }
    if (member.deep() != 1) {
      fields.add("deep = " + member.deep());
    }
    fields.add("part = " + role);
    String name = put(word, placed(member.o(), member.to(), both), fields);
    for (Profile.Point point : profile.points()) {
      points.add(
          "{ guide = " + name + " at = " + point.at().written() + " up = " + point.up() + " }");
    }
    return name;
  }

  private Guide placed(int from, int to, boolean both) {
    if (both) {
      return new Guide("both", deck.left() - from, List.of());
    }
    if (2 * from <= deck.left() + deck.right() && 2 * to >= deck.left() + deck.right()) {
      return new Guide("center", from + (to - from) / 2, List.of());
    }
    return to < 0
        ? new Guide("left", deck.left() - from, List.of())
        : new Guide("right", to - deck.right(), List.of());
  }

  private String put(String word, Guide place, List<String> fields) {
    return Roles.named(guides, word, new Guide(place.side(), place.across(), fields));
  }

  /// A guide that builds nothing, beside or on the deck at a column and a height. Mirrored columns
  /// share one with a leg on each side.
  String deck(int column, int height) {
    boolean under = height < deck.soffit();
    int up = height - (under ? deck.soffit() : 0);
    var fields = new ArrayList<String>();
    if (under) {
      fields.add("base = soffit");
    }
    if (up != 0) {
      fields.add("up = " + up);
    }
    String word = under ? "under" : height > deck.parapet() ? "over" : "rail";
    int mirrored = deck.left() + deck.right() - column;
    Guide place =
        column == mirrored
            ? new Guide("center", column, List.of())
            : new Guide(
                "both",
                column < mirrored ? deck.left() - column : column - deck.right(),
                List.of());
    return put(word, place, fields);
  }

  /// A guide of the center line that builds nothing, over a stretch at a height over the deck.
  String stretch(String word, Fraction from, Fraction to, int height) {
    var fields = new ArrayList<String>();
    if (!from.isZero()) {
      fields.add("from = " + from.written());
    }
    if (!to.equals(new Fraction(1, 1))) {
      fields.add("to = " + to.written());
    }
    if (height != 0) {
      fields.add("up = " + height);
    }
    return put(word, new Guide("center", 0, List.of()), fields);
  }

  /// The guide with a name, or nothing where the name is that of a support.
  @Nullable Guide get(String name) {
    return guides.get(name);
  }

  /// How far a column lies outward of the column that a guide's record stands on, which is what an
  /// end of a brace on it is moved across.
  int outward(String name, int column) {
    Guide guide = requireNonNull(get(name));
    int mirrored = deck.left() + deck.right() - column;
    return switch (guide.side()) {
      case "left" -> deck.left() - guide.across() - column;
      case "right" -> column - deck.right() - guide.across();
      case "both" ->
          column <= mirrored
              ? deck.left() - guide.across() - column
              : column - deck.right() - guide.across();
      default -> column - guide.across();
    };
  }
}
