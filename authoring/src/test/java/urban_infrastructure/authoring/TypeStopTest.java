package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import earthworks.authoring.Refusal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/// Each stop of a type: what `docs/types.md` lists under "The structure and its type" and the
/// others that the library makes. The reason names the type, and the record, field and value where
/// there is one.
final class TypeStopTest {
  private static final long LENGTH = 24;

  private static final Name T = new Name("t");

  /// A stop: the type's members, the kind it is read as, the deck and the kit it is laid with, the
  /// reason after "cannot be laid out: " and the member at fault.
  private record Case(
      StructureType.Kind kind,
      String members,
      TypeDeck deck,
      Kit kit,
      String cause,
      Optional<StopSubject> subject) {}

  private static StopSubject member(String member) {
    return new StopSubject(T, new Name(member));
  }

  private static StopSubject field(String member, int row, String field) {
    return new StopSubject(T, new Name(member), row, new Name(field));
  }

  private static Case bridge(String members, String cause, StopSubject subject) {
    return new Case(
        StructureType.Kind.BRIDGE,
        "abutment = stone " + members,
        TypeDeck.section(new Name("deck_5")),
        TypeSite.kit(),
        cause,
        Optional.ofNullable(subject));
  }

  private static Case carried(String members, String cause, StopSubject subject) {
    Case own = bridge(members, cause, subject);
    return new Case(
        own.kind(), own.members(), TypeDeck.carried(5, 1), own.kit(), cause, own.subject());
  }

  private static Case lacking(String name, String members, String cause, StopSubject subject) {
    Case own = bridge(members, cause, subject);
    return new Case(
        own.kind(), own.members(), own.deck(), TypeSite.kit(name), cause, own.subject());
  }

  /// The same case with a kit that lacks one name.
  private static Case lacking(String name, Case own) {
    return new Case(
        own.kind(), own.members(), own.deck(), TypeSite.kit(name), own.cause(), own.subject());
  }

  private static Case wall(String members, String cause, StopSubject subject) {
    return new Case(
        StructureType.Kind.WALL,
        "part = stone " + members,
        TypeDeck.none(),
        TypeSite.kit(),
        cause,
        Optional.ofNullable(subject));
  }

  private static Case tunnel(String members, String cause, StopSubject subject) {
    return new Case(
        StructureType.Kind.TUNNEL,
        members,
        TypeDeck.carried(5, 1),
        TypeSite.kit(),
        cause,
        Optional.ofNullable(subject));
  }

  private static final String LINED = "lining = [{ part = stone }] ";

  private static final String GUIDE = "guides = [{ name = a }] ";

  /// What a guide's points and their join do not go with.
  static Stream<Arguments> points() {
    String two = "points = [{ guide = a at = 0 }, { guide = a at = 1 }]";
    return Stream.of(
            bridge(
                "guides = [{ name = a join = smooth }]",
                "record 1 of guides: join is written, which belongs only with points",
                field("guides", 0, "join")),
            bridge(
                "guides = [{ name = a up_middle = 2 }] " + two,
                "record 1 of guides: up_middle is written, and a guide with points has none",
                field("guides", 0, "up_middle")),
            bridge(
                "guides = [{ name = a up_end = 2 }] " + two,
                "record 1 of guides: up_end is written, and a guide with points has none",
                field("guides", 0, "up_end")),
            bridge(
                "guides = [{ name = a share_middle = 1/8 }] " + two,
                "record 1 of guides: share_middle is written, and a guide with points has none",
                field("guides", 0, "share_middle")),
            bridge(
                "guides = [{ name = a share_end = 1/8 }] " + two,
                "record 1 of guides: share_end is written, and a guide with points has none",
                field("guides", 0, "share_end")),
            bridge(
                GUIDE + "points = [{ guide = a at = 0 }]",
                "record 1 of guides: it has 1 point, and a guide with points has 2 to 64",
                field("guides", 0, "name")),
            bridge(
                GUIDE + "points = [{ guide = a at = 1/2 }, { guide = a at = 1/2 }]",
                "record 2 of points: at is not above that of the point before it of guide a",
                field("points", 1, "at")),
            bridge(
                "guides = [{ name = a }, { name = b }] points = [{ guide = a at = 1/2 },"
                    + " { guide = b at = 0 }, { guide = a at = 1/4 }]",
                "record 3 of points: at is not above that of the point before it of guide a",
                field("points", 2, "at")),
            bridge(
                "supports = [{ name = s part = p at = 0 }] points = [{ guide = s at = 0 }]",
                "record 1 of points: guide is s, which is not a guide",
                field("points", 0, "guide")),
            bridge(
                GUIDE + "points = [{ guide = a at = 3/2 }]",
                "record 1 of points: at is 3/2, outside 0 to 1",
                field("points", 0, "at")),
            bridge(
                GUIDE + "points = [{ guide = a at = 0 up = 385 }]",
                "record 1 of points: up is 385, outside -384 to 384",
                field("points", 0, "up")),
            bridge(
                GUIDE + "points = [{ guide = a at = 0 share = 5 }]",
                "record 1 of points: share is 5/1, outside -4 to 4",
                field("points", 0, "share")),
            bridge(
                GUIDE + "points = [{ guide = a at = 0 across = 65 }]",
                "record 1 of points: across is 65, outside -64 to 64",
                field("points", 0, "across")),
            bridge(
                GUIDE + "points = " + points(65),
                "record 65 of points: guide a has more than 64 points",
                field("points", 64, "guide")),
            bridge(
                GUIDE + "points = " + points(4097),
                "points has 4097 records, more than 4096",
                member("points")),
            bridge(
                "supports = [{ part = p every = 8 }, { part = q at = 1/4 to = a }]"
                    + " guides = [{ name = a over = span }]"
                    + " points = [{ guide = a at = 0 }, { guide = a at = 1 across = 2 }]",
                "record 2 of supports: it holds up a, which runs over the spans and changes"
                    + " across, and a support with at cannot follow that",
                field("supports", 1, "to")))
        .map(Arguments::of);
  }

  /// Points of guide `a` at rising places.
  private static String points(int count) {
    return IntStream.range(0, count)
        .mapToObj(i -> "{ guide = a at = " + (i + 1) + "/10007 }")
        .collect(Collectors.joining(", ", "[", "]"));
  }

  /// Ranges, fields that exclude each other or belong together, and names.
  static Stream<Arguments> values() {
    return Stream.of(
            bridge(
                "guides = [{ name = a up = 400 }]",
                "record 1 of guides: up is 400, outside -384 to 384",
                field("guides", 0, "up")),
            bridge(
                "guides = [{ name = a share = 5 }]",
                "record 1 of guides: share is 5/1, outside -4 to 4",
                field("guides", 0, "share")),
            bridge("max_span = 0", "max_span is 0, outside 1 to 4096", member("max_span")),
            bridge(
                "underside_deep = 2",
                "underside_deep is written, which belongs only with underside",
                member("underside_deep")),
            bridge(
                "underside = stone underside_deep = 17",
                "underside_deep is 17, outside 1 to 16",
                member("underside_deep")),
            bridge(
                "guides = [{ name = a side = both }]"
                    + " braces = [{ brace = x from = a to = a to_side = opposite every = 4"
                    + " clear_over_deck = -1 }]",
                "record 1 of braces: clear_over_deck is -1, outside 0 to 384",
                field("braces", 0, "clear_over_deck")),
            bridge(
                "supports = [{ part = p every = 6 down = 3 }]",
                "record 1 of supports: down is written, which belongs only with bearing = none",
                field("supports", 0, "down")),
            bridge(
                "supports = [{ part = p every = 6 bearing = none }]",
                "record 1 of supports: bearing = none needs down, how far a leg reaches",
                field("supports", 0, "down")),
            bridge(
                "abutments = none abutment = p",
                "abutment is written, which belongs only with a type that has abutments",
                member("abutment")),
            bridge(
                "supports = [{ part = p every = 6 at = 1/2 }]",
                "record 1 of supports: a support has exactly one of every and at",
                field("supports", 0, "at")),
            bridge(
                "supports = [{ part = p }]",
                "record 1 of supports: a support has exactly one of every and at",
                field("supports", 0, "at")),
            bridge(
                "supports = [{ part = p at = 0 least = 2 }]",
                "record 1 of supports: least is written, which belongs only with every",
                field("supports", 0, "least")),
            bridge(
                "supports = [{ part = p every = 6 within = 2 }]",
                "record 1 of supports: within is written, which belongs only with at",
                field("supports", 0, "within")),
            bridge(
                "supports = [{ part = p every = 6 cap_deep = 2 }]",
                "record 1 of supports: cap_deep is written, which belongs only with cap",
                field("supports", 0, "cap_deep")),
            bridge(
                "supports = [{ part = p every = 6 cap = c rise = 2 }]",
                "record 1 of supports: cap is written, which belongs only with a support with"
                    + " neither to nor a rise",
                field("supports", 0, "cap")),
            bridge(
                "supports = [{ part = p every = 6 footing_out = 2 }]",
                "record 1 of supports: footing_out is written, which belongs only with footing",
                field("supports", 0, "footing_out")),
            bridge(
                "sections = [{ section = s follows = a long = 2 }]",
                "record 1 of sections: long is written, which belongs only with every",
                field("sections", 0, "long")))
        .map(Arguments::of);
  }

  /// The words for where repeated supports and sections start, where they don't belong.
  static Stream<Arguments> starts() {
    return Stream.of(
            bridge(
                "supports = [{ part = p at = 0 spacing = fixed }]",
                "record 1 of supports: spacing is written, which belongs only with every",
                field("supports", 0, "spacing")),
            bridge(
                "supports = [{ part = p at = 0 start = 5 }]",
                "record 1 of supports: start is written, which belongs only with every",
                field("supports", 0, "start")),
            bridge(
                "supports = [{ part = p every = 6 start = 5 }]",
                "record 1 of supports: start is written, which belongs only with spacing = fixed",
                field("supports", 0, "start")),
            bridge(
                "supports = [{ part = p every = 6 spacing = even start = 0 }]",
                "record 1 of supports: start is written, which belongs only with spacing = fixed",
                field("supports", 0, "start")),
            bridge(
                "supports = [{ part = p every = 6 spacing = fixed start = 4097 }]",
                "record 1 of supports: start is 4097, outside 0 to 4096",
                field("supports", 0, "start")),
            bridge(
                "slots = [{ name = s follows = a spacing = even }]",
                "record 1 of slots: spacing is written, which belongs only with every",
                field("slots", 0, "spacing")),
            bridge(
                "slots = [{ name = s follows = a every = 6 start = 5 }]",
                "record 1 of slots: start is written, which belongs only with spacing = fixed",
                field("slots", 0, "start")),
            bridge(
                "sections = [{ section = s follows = a spacing = fixed }]",
                "record 1 of sections: spacing is written, which belongs only with every",
                field("sections", 0, "spacing")),
            bridge(
                "sections = [{ section = s follows = a start = 5 }]",
                "record 1 of sections: start is written, which belongs only with every",
                field("sections", 0, "start")),
            bridge(
                "sections = [{ section = s follows = a every = 6 start = 5 }]",
                "record 1 of sections: start is written, which belongs only with spacing = fixed",
                field("sections", 0, "start")),
            bridge(
                "sections = [{ section = s follows = a every = 6 spacing = even start = 0 }]",
                "record 1 of sections: start is written, which belongs only with spacing = fixed",
                field("sections", 0, "start")),
            bridge(
                "sections = [{ section = s follows = a every = 6 spacing = fixed start = 4097 }]",
                "record 1 of sections: start is 4097, outside 0 to 4096",
                field("sections", 0, "start")))
        .map(Arguments::of);
  }

  /// Braces, and what two records may not say together.
  static Stream<Arguments> braces() {
    return Stream.of(
            bridge(
                "braces = [{ brace = b from = a to = a every = 4 at = 1/2 }]",
                "record 1 of braces: a brace has at most one of every and at",
                field("braces", 0, "at")),
            bridge(
                "braces = [{ brace = b from = a to = a spacing = fixed at = 1/2 }]",
                "record 1 of braces: spacing is written, which belongs only with every",
                field("braces", 0, "spacing")),
            bridge(
                "braces = [{ brace = b from = a to = a every = 4 reach = 1/8 }]",
                "record 1 of braces: reach is written, which belongs only with at, or a support at"
                    + " one end without every",
                field("braces", 0, "reach")),
            bridge(
                "guides = [{ name = a from = 1/2 to = 1/2 }]",
                "record 1 of guides: from has to be less than to",
                field("guides", 0, "to")),
            bridge(
                "guides = [{ name = a from = 2/5 to = 41/100 }]",
                "record 1 of guides: it starts at station 10 and ends at station 10 of the structure",
                field("guides", 0, "to")),
            bridge(
                "guides = [{ name = a over = span }]",
                "record 1 of guides: over = span needs exactly one support that has every, not 0",
                field("guides", 0, "over")),
            bridge(
                "guides = [{ name = a over = span }]"
                    + " supports = [{ part = p every = 6 }, { part = p every = 8 }]",
                "record 1 of guides: over = span needs exactly one support that has every, not 2",
                field("guides", 0, "over")),
            bridge(
                "guides = [{ name = a }, { name = b }] braces = [{ brace = x from = a to = b }]",
                "record 1 of braces: it has no every or at, and no support at either end",
                field("braces", 0, "every")),
            bridge(
                "guides = [{ name = a side = both }, { name = a_left }]",
                "record 2 of guides: two have the name a_left once _left and _right are added",
                field("guides", 1, "name")),
            bridge(
                "guides = [{ name = a }] supports = [{ name = a part = p every = 6 }]",
                "record 1 of supports: two have the name a once _left and _right are added",
                field("supports", 0, "name")),
            bridge(
                "guides = [{ name = a }]"
                    + " slots = [{ name = s follows = a }, { name = s follows = a }]",
                "record 2 of slots: two have the name s once _left and _right are added",
                field("slots", 1, "name")),
            bridge(
                "supports = [{ name = s part = p every = 6 side = both }]"
                    + " braces = [{ brace = x from = s to = s }]",
                "record 1 of braces: a brace whose ends are one support has to_side = opposite",
                field("braces", 0, "to_side")),
            bridge(
                "supports = [{ name = s part = p every = 6 side = both }]"
                    + " braces = [{ brace = x from = s to = s to_side = opposite every = 2 }]",
                "record 1 of braces: a brace whose ends are one support has no every, at or reach",
                field("braces", 0, "to")),
            bridge(
                "supports = [{ name = s part = p every = 6 }, { name = u part = p at = 1 }]"
                    + " braces = [{ brace = x from = s to = u }]",
                "record 1 of braces: a brace between two supports has an at or an every",
                field("braces", 0, "every")),
            bridge(
                "guides = [{ name = a }, { name = b side = both }]"
                    + " braces = [{ brace = x from = a to = b to_side = opposite every = 4 }]",
                "record 1 of braces: to_side = opposite needs side = both at both ends",
                field("braces", 0, "to_side")))
        .map(Arguments::of);
  }

  static Stream<Arguments> wallsAndTunnels() {
    return Stream.of(
            wall(
                "coping_out = 1",
                "coping_out is written, which belongs only with coping",
                member("coping_out")),
            wall(
                "footing_deep = 2",
                "footing_deep is written, which belongs only with footing",
                member("footing_deep")),
            wall(
                "top = line top_up = 1",
                "top_up is written, which belongs only with top = crest",
                member("top_up")),
            wall("thick = 34", "thick is 34, outside 1 to 33", member("thick")),
            wall(
                "courses = [{ part = band deep = 3 every = 3 }]",
                "record 1 of courses: every is 3, which is not more than deep, 3",
                field("courses", 0, "every")),
            tunnel(
                "lining = []",
                "lining has no record, and a tunnel needs one at least",
                member("lining")),
            tunnel(
                LINED + "rib_every = 4",
                "rib_every is written, which belongs only with rib",
                member("rib_every")),
            tunnel(
                LINED + "rib = r rib_long = 6",
                "rib_long is 6, which is not less than rib_every, 6",
                member("rib_long")),
            tunnel(
                LINED + "portal_form = flush portal_up = 1",
                "portal_up is written, which belongs only with a headwall or a collar",
                member("portal_up")),
            bridge(
                "sections = [{ follows = a }]",
                "record 1 of sections: a record of sections has exactly one of section and part",
                field("sections", 0, "part")),
            wall(
                "sections = [{ section = s part = p follows = a }]",
                "record 1 of sections: a record of sections has exactly one of section and part",
                field("sections", 0, "part")),
            tunnel(
                LINED + "portal_long = 2",
                "portal_long is written, which belongs only with portal_section",
                member("portal_long")),
            tunnel(
                LINED + "portal_section = gable portal_long = 0",
                "portal_long is 0, outside 1 to 64",
                member("portal_long")),
            tunnel(
                LINED + "portal_section = gable portal_long = 65",
                "portal_long is 65, outside 1 to 64",
                member("portal_long")),
            beside("portal = p", "portal"),
            beside("portal_form = headwall", "portal_form"),
            beside("portal_up = 2", "portal_up"),
            beside("portal_out = 3", "portal_out"))
        .map(Arguments::of);
  }

  /// A member of a portal's forms written beside `portal_section`.
  private static Case beside(String written, String member) {
    return tunnel(
        LINED + "portal_section = gable " + written,
        member + " is written, and portal_section draws the portal instead",
        member(member));
  }

  private static Case unwidened(String members, String cause, StopSubject subject) {
    Case own = tunnel(members, cause, subject);
    return new Case(own.kind(), own.members(), TypeDeck.none(), own.kit(), cause, own.subject());
  }

  /// What a tunnel finds wrong once it is laid.
  static Stream<Arguments> tunnelsLaid() {
    return Stream.of(
            unwidened(
                LINED, "a tunnel with a path of its own needs clear_width", member("clear_width")),
            unwidened(
                LINED + "section = ring",
                "a tunnel with a path of its own needs clear_width",
                member("clear_width")),
            tunnel(
                LINED + "clear_width = 3",
                "clear_width is 3, narrower than the 5 of the deck it carries. Widen it, or leave"
                    + " clear_width out so that it takes the deck's width",
                member("clear_width")),
            // An even width reaches one block less far to the left, where the deck sticks out.
            tunnel(
                LINED + "clear_width = 4",
                "clear_width is 4, narrower than the 5 of the deck it carries. Widen it, or leave"
                    + " clear_width out so that it takes the deck's width",
                member("clear_width")),
            tunnel(
                LINED + "rib = r rib_long = 30 rib_every = 40",
                "a rib is longer than the tunnel, 30 stations",
                member("rib_long")),
            // The line goes round the corner of the clear space, and its joint would not.
            tunnel(
                LINED
                    + "clear_width = 7 guides = [{ name = a side = left across = 2 up = 5 part = rib },"
                    + " { name = b side = left up = 7 part = rib }]"
                    + " braces = [{ brace = x joint = y from = a to = b to_across = -1 every = 8 }]",
                "record 1 of braces: a joint would take the block at 0, 71, -3, which is the clear"
                    + " space",
                field("braces", 0, "joint")))
        .map(Arguments::of);
  }

  /// What a bridge finds wrong once it is laid.
  static Stream<Arguments> bridgesLaid() {
    return Stream.of(
            bridge(
                "guides = [{ name = a up = -4 part = rib }]"
                    + " sections = [{ section = deck_1 follows = a long = 30 every = 40 }]",
                "record 1 of sections: long is 30, more than the structure is long",
                field("sections", 0, "long")),
            bridge(
                "guides = [{ name = a up = -4 part = rib }, { name = b up = 4 part = rib }]"
                    + " sections = [{ section = far follows = a }]",
                "the structure reaches more than 4096 blocks from its line",
                member("guides")),
            // The column the slot is placed from climbs and the guide it follows does not.
            bridge(
                "guides = [{ name = a side = right part = rib },"
                    + " { name = b side = right across = 3 up_end = 8 part = rib }]"
                    + " slots = [{ name = s follows = a across = 3 }]",
                "record 1 of slots: its places are not at one distance from the cells they can be"
                    + " placed from, which one slot cannot say",
                field("slots", 0, "follows")))
        .map(Arguments::of);
  }

  static Stream<Arguments> counts() {
    String guides =
        IntStream.range(0, 65)
            .mapToObj(i -> "{ name = g" + i + " }")
            .collect(Collectors.joining(", "));
    return Stream.of(
            bridge(
                "guides = [" + guides + "]",
                "guides has 65 records, more than 64",
                member("guides")))
        .map(Arguments::of);
  }

  /// What is found only once the type is laid along a line.
  static Stream<Arguments> layouts() {
    return Stream.of(
            bridge(
                "supports = [{ part = p at = 1/2 long = 64 }]",
                "record 1 of supports: long is 64, more than the 25 stations of the structure",
                field("supports", 0, "long")),
            bridge(
                "max_span = 8 supports = [{ part = p at = 0 }, { part = p at = 1 }]",
                "the span from station 2 to station 22 is 21 stations, more than max_span, 8",
                member("max_span")),
            carried(
                "guides = [{ name = a up = -5 }, { name = b up = -3 }]"
                    + " braces = [{ brace = x from = a to = b every = 6 }]",
                "record 1 of braces: a line has no built section at station 6 to be placed from",
                field("braces", 0, "from")),
            carried(
                "guides = [{ name = a up = -4 part = rib }, { name = b up = 4 part = rib }]"
                    + " braces = [{ brace = x from = a to = b every = 6 }]",
                "record 1 of braces: a line would take the block at 0, 64, 0, which is the deck of"
                    + " the host or the clear space",
                field("braces", 0, "from")),
            lacking(
                "x",
                "guides = [{ name = a up = -4 part = rib }]"
                    + " braces = [{ brace = x from = a to = a every = 6 }]",
                "record 1 of braces: the kit test (test:kits/test.aekit) has no brace x",
                field("braces", 0, "brace")),
            lacking(
                "rib",
                "guides = [{ name = a up = -4 part = rib }]",
                "record 1 of guides: the kit test (test:kits/test.aekit) has no role rib",
                field("guides", 0, "part")),
            lacking(
                "s",
                "guides = [{ name = a up = -4 part = rib }]"
                    + " sections = [{ section = s follows = a }]",
                "record 1 of sections: the kit test (test:kits/test.aekit) has no section s",
                field("sections", 0, "section")),
            // No place is planned every 64 blocks, and the kit is asked for the names all the same.
            lacking(
                "pile",
                "supports = [{ part = pile every = 64 }]",
                "record 1 of supports: the kit test (test:kits/test.aekit) has no role pile",
                field("supports", 0, "part")),
            lacking(
                "pad",
                "supports = [{ part = pile every = 64 footing = pad }]",
                "record 1 of supports: the kit test (test:kits/test.aekit) has no role pad",
                field("supports", 0, "footing")),
            lacking(
                "head",
                "supports = [{ part = pile every = 64 cap = head }]",
                "record 1 of supports: the kit test (test:kits/test.aekit) has no role head",
                field("supports", 0, "cap")),
            // The wall is 4 high, so the course has no block of it.
            lacking(
                "band",
                wall(
                    "top_height = 4 courses = [{ part = band offset = 100 }]",
                    "record 1 of courses: the kit test (test:kits/test.aekit) has no role band",
                    field("courses", 0, "part"))),
            bridge(
                "sections = [{ section = deck_1 follows = a }]",
                "record 1 of sections: it follows a, which is not a guide",
                field("sections", 0, "follows")),
            tunnel(
                "lining = [{ part = stone where = roof }]",
                "the layers together do not cover all four sides",
                member("lining")),
            tunnel(
                LINED + "guides = [{ name = a part = rib up = 2 }]",
                "record 1 of guides: it would take a cell of the clear space at station 0",
                field("guides", 0, "part")))
        .map(Arguments::of);
  }

  /// What a single block of `sections` and a drawn portal find wrong once they are laid.
  static Stream<Arguments> blocksAndPortalsLaid() {
    return Stream.of(
            tunnel(
                LINED + "guides = [{ name = a up = 2 }] sections = [{ part = p follows = a }]",
                "record 1 of sections: it would take a cell of the clear space at station 0",
                field("sections", 0, "part")),
            tunnel(
                LINED + "portal_section = hand",
                "section hand of the kit does not leave the clear space empty",
                member("portal_section")),
            tunnel(
                LINED + "portal_section = gable portal_long = 26",
                "a portal is longer than the tunnel, 26 stations",
                member("portal_long")))
        .map(Arguments::of);
  }

  @ParameterizedTest
  @MethodSource({
    "values",
    "starts",
    "points",
    "braces",
    "wallsAndTunnels",
    "counts",
    "layouts",
    "tunnelsLaid",
    "blocksAndPortalsLaid",
    "bridgesLaid"
  })
  void stopsWithTheTypeRecordFieldAndValue(Case stop) {
    assertStops(stop, TypeSite.straight(LENGTH), TypeRequest.Choices.none());
  }

  /// A share of a long structure's length can put a guide further than a solved file can say.
  @Test
  void aGuideTooFarFromTheHeightOfItsLineStops() {
    assertStops(
        bridge(
            "guides = [{ name = a share = 4 share_end = 4 }]",
            "record 1 of guides: it reaches 4800 blocks from the height of the line",
            field("guides", 0, "up")),
        TypeSite.straight(1200),
        TypeRequest.Choices.none());
  }

  private static TypeRequest.Choices drawn(String section) {
    return new TypeRequest.Choices(
        OptionalLong.empty(),
        Optional.empty(),
        OptionalLong.empty(),
        OptionalLong.empty(),
        OptionalLong.empty(),
        Optional.of(new Name(section)));
  }

  /// The layers of a type are not built where a section of the kit draws the lining, so their roles
  /// are not asked of the kit. A flush portal asks for none either.
  @Test
  void aDrawnLiningAsksTheKitForNoLayer() {
    Case own =
        unwidened(
            LINED + "clear_width = 3 clear_height = 3 portal_form = flush", "", member("lining"));
    Case without =
        new Case(
            own.kind(),
            own.members(),
            own.deck(),
            TypeSite.kit("stone"),
            own.cause(),
            own.subject());

    lay(without, TypeSite.straight(LENGTH), drawn("ring"));
  }

  @Test
  void aStructureWithoutAKitPathIsToldByTheMemberThatNamesTheFile() {
    var types = TypeText.read("bridge_type t { abutment = stone }");
    var type = StructureType.read(TypeSite.problem(types), T, StructureType.Kind.BRIDGE);
    var request =
        new TypeRequest(
            TypeSite.straight(LENGTH),
            TypeSite.engine(),
            TypeSite.kit("gone"),
            Ground.level(40),
            TypeSite.ROLES,
            TypeDeck.section(new Name("gone")),
            TypeRequest.Choices.none());

    Refusal refusal = assertThrows(Refusal.class, () -> TypeLayout.lay(type, request));

    assertEquals(
        "The kit test (the file that kit of arch names) has no section gone, which the deck is"
            + " drawn from.",
        refusal.getMessage());
  }

  /// A drawn portal is the whole of a portal, so neither a portal's role nor, where the lining is
  /// drawn too, a layer's is asked of the kit.
  @Test
  void aDrawnPortalAsksTheKitForNoRole() {
    Case own =
        unwidened(
            LINED + "clear_width = 3 clear_height = 3 portal_section = gable",
            "",
            member("lining"));
    Case without =
        new Case(
            own.kind(),
            own.members(),
            own.deck(),
            TypeSite.kit("stone"),
            own.cause(),
            own.subject());

    lay(without, TypeSite.straight(LENGTH), drawn("ring"));
  }

  @Test
  void aPortalSectionThatCannotBeTurnedStops() {
    assertStops(
        tunnel(
            LINED + "portal_section = stuck",
            "section stuck of the kit cannot be drawn: cannot turn to west the block test:rail",
            member("portal_section")),
        TypeSite.line(
            List.of(new Position(LENGTH, 64, 0), new Position(0, 64, 0)), List.of(0L, 0L)),
        TypeRequest.Choices.none());
  }

  @Test
  void aSectionThatReachesIntoTheClearSpaceStops() {
    assertStops(
        unwidened(
            LINED + "clear_width = 5",
            "section ring of the kit does not leave the clear space empty",
            member("lining")),
        TypeSite.straight(LENGTH),
        drawn("ring"));
  }

  @Test
  void aSectionNarrowerInsideThanTheCarriedDeckStops() {
    String wider = " of the deck it carries. Widen it";

    assertStops(
        tunnel(
            LINED,
            "section ring of the kit is 3 wide inside, narrower than the 5" + wider,
            member("lining")),
        TypeSite.straight(LENGTH),
        drawn("ring"));
    // As wide as the deck, but one block to the left of it.
    assertStops(
        tunnel(
            LINED,
            "section lopsided of the kit is 4 wide inside, narrower than the 5" + wider,
            member("lining")),
        TypeSite.straight(LENGTH),
        drawn("lopsided"));
  }

  /// A line cannot be laid farther inside a corner than its legs are long.
  @Test
  void aStructureThatCannotBeLaidPastABendStops() {
    StructureLine bend =
        TypeSite.line(
            List.of(new Position(0, 64, 0), new Position(20, 64, 0), new Position(20, 64, 20)),
            List.of(0L, 2L, 0L));
    Case stop = bridge("guides = [{ name = a side = right across = 30 part = rib }]", "", null);

    Refusal refusal =
        assertThrows(Refusal.class, () -> lay(stop, bend, TypeRequest.Choices.none()));

    assertEquals(
        "The structure reaches 32 to the right of its line, where the line cannot be laid past a"
            + " bend. Give the bend another radius or the structure another width.",
        refusal.getMessage());
  }

  @Test
  void aSpanOfTheStructuresOwnBelowOneIsAFaultOfTheCaller() {
    IllegalArgumentException fault =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new TypeRequest.Choices(
                    OptionalLong.of(0),
                    Optional.empty(),
                    OptionalLong.empty(),
                    OptionalLong.empty(),
                    OptionalLong.empty(),
                    Optional.empty()));

    assertEquals("span is 0, and it has to be at least 1", fault.getMessage());
  }

  private static TypeLayout lay(Case stop, StructureLine line, TypeRequest.Choices choices) {
    String kind =
        switch (stop.kind()) {
          case BRIDGE -> "bridge_type";
          case WALL -> "wall_type";
          case TUNNEL -> "tunnel_type";
        };
    Map<String, Element> types = TypeText.read(kind + " t { " + stop.members() + " }");

    StructureType type = StructureType.read(TypeSite.problem(types), T, stop.kind());
    return TypeLayout.lay(
        type,
        new TypeRequest(
            line,
            TypeSite.engine(),
            stop.kit(),
            Ground.level(40),
            TypeSite.ROLES,
            stop.deck(),
            choices,
            Optional.of("test:kits/test.aekit")));
  }

  private static void assertStops(Case stop, StructureLine line, TypeRequest.Choices choices) {
    Refusal refusal = assertThrows(Refusal.class, () -> lay(stop, line, choices));

    Stopped stopped = refusal.stopped();
    String reason = "The type t cannot be laid out: " + stop.cause() + ".";
    assertEquals(reason, stopped.summary());
    assertEquals(1, stopped.stops().size());
    Stop at = stopped.stops().getFirst();
    assertEquals(stop.subject(), at.subject());
  }
}
