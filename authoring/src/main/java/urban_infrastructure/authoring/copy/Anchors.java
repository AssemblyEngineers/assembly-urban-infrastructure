package urban_infrastructure.authoring.copy;

import java.util.List;
import org.jspecify.annotations.Nullable;

/// What stands where, so that an end of a brace can be tied to it: the members, the supports and
/// the deck.
///
/// @param members the members
/// @param supports the supports
/// @param deck the deck
/// @param length the number of the line's last station
record Anchors(List<Member> members, List<Support> supports, Deck deck, int length) {
  /// What has a block at a place, or null.
  @Nullable Anchor at(At at) {
    for (int i = 0; i < members.size(); i++) {
      if (members.get(i).holds(at)) {
        return new Anchor.OnMember(i);
      }
    }
    Anchor support = support(at);
    if (support != null) {
      return support;
    }
    return deck.section().containsKey(Spot.of(at)) ? new Anchor.OnDeck(at.o(), at.dy()) : null;
  }

  /// The support with a leg at a place, or null.
  Anchor.@Nullable OnSupport support(At at) {
    for (int i = 0; i < supports.size(); i++) {
      Support held = supports.get(i);
      for (Leg leg : held.legs()) {
        boolean along = at.t() >= leg.first() && at.t() <= leg.last() && at.dy() <= leg.top();
        boolean here = at.o() >= leg.o() && at.o() <= leg.to();
        int mirrored = deck.left() + deck.right() - at.o();
        boolean there = held.both() && mirrored >= leg.o() && mirrored <= leg.to();
        if (along && (here || there)) {
          return new Anchor.OnSupport(i);
        }
      }
    }
    return null;
  }

  /// The height of an end on something at a station: its highest cell. Null where it does not run.
  @Nullable Integer height(Anchor anchor, int station) {
    return switch (anchor) {
      case Anchor.OnMember on -> {
        Member member = members.get(on.member());
        yield member.runsAt(station) ? member.topAt(station) : null;
      }
      case Anchor.OnSupport on ->
          supports.get(on.support()).stations().contains(station)
              ? supports.get(on.support()).first().top()
              : null;
      case Anchor.OnDeck on -> station >= 0 && station <= length ? on.height() : null;
    };
  }

  /// The first and last station that something runs at, on a structure of a length.
  int[] stretch(Anchor anchor, int length) {
    if (anchor instanceof Anchor.OnMember on) {
      return new int[] {members.get(on.member()).first(), members.get(on.member()).last()};
    }
    return new int[] {0, length};
  }
}
