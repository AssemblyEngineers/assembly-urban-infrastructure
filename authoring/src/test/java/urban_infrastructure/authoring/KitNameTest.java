package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import earthworks.authoring.Refusal;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/// Every name that a type writes is asked of the kit before anything is laid. Each case here would
/// stop, or fail the test, on the way to laying its structure: a tunnel with a path of its own and
/// no width, and a bridge or a wall on ground that must not be asked. So the kit's stop shows that
/// the name was asked for first.
final class KitNameTest {
  private static final Name T = new Name("t");

  /// A support of a bridge, which has the ground asked before anything of its guides or abutments.
  private static final String BRIDGE = "supports = [{ part = pile at = 1/2 }] ";

  private static final String WALL = "top_height = 4 ";
  private static final String LINED = "lining = [{ part = stone }] ";

  private record Case(
      StructureType.Kind kind,
      String members,
      String lacks,
      Optional<String> lining,
      String cause,
      StopSubject subject) {
    @Override
    public String toString() {
      return kind + " " + cause;
    }
  }

  private static Case asks(
      StructureType.Kind kind, String members, String what, String name, String member) {
    return new Case(
        kind,
        members,
        name,
        Optional.empty(),
        "the kit test (the file that kit of arch names) has no " + what + " " + name,
        new StopSubject(T, new Name(member)));
  }

  /// A name in a record of a member.
  private static Case asks(
      StructureType.Kind kind,
      String members,
      String what,
      String name,
      String member,
      int row,
      String field) {
    Case own = asks(kind, members, what, name, member);
    return new Case(
        kind,
        members,
        name,
        Optional.empty(),
        "record " + (row + 1) + " of " + member + ": " + own.cause(),
        new StopSubject(T, new Name(member), row, new Name(field)));
  }

  private static Case drawn(String lining, Case own) {
    return new Case(
        own.kind(), own.members(), own.lacks(), Optional.of(lining), own.cause(), own.subject());
  }

  private static Stream<Case> bridges() {
    var kind = StructureType.Kind.BRIDGE;
    String own = BRIDGE + "abutment = stone ";
    return Stream.of(
        asks(
            kind,
            own + "guides = [{ name = a up = -4 part = rib }]",
            "role",
            "rib",
            "guides",
            0,
            "part"),
        asks(kind, BRIDGE + "abutment = sill", "role", "sill", "abutment"),
        asks(
            kind,
            own + "guides = [{ name = a }] sections = [{ section = s follows = a }]",
            "section",
            "s",
            "sections",
            0,
            "section"));
  }

  private static Stream<Case> walls() {
    var kind = StructureType.Kind.WALL;
    String own = WALL + "part = stone ";
    String guided = own + "guides = [{ name = a side = right }] ";
    String supported = "supports = [{ part = pile at = 1/2 side = right across = 4 rise = -2";
    return Stream.of(
        asks(kind, WALL + "part = gone", "role", "gone", "part"),
        asks(kind, own + "footing = pad", "role", "pad", "footing"),
        asks(kind, own + "courses = [{ part = band }]", "role", "band", "courses", 0, "part"),
        asks(kind, own + "coping = lid", "role", "lid", "coping"),
        asks(
            kind,
            own + "guides = [{ name = a side = right part = rib }]",
            "role",
            "rib",
            "guides",
            0,
            "part"),
        asks(
            kind,
            guided + "sections = [{ section = s follows = a }]",
            "section",
            "s",
            "sections",
            0,
            "section"),
        asks(kind, own + supported + " }]", "role", "pile", "supports", 0, "part"),
        asks(kind, own + supported + " footing = pad }]", "role", "pad", "supports", 0, "footing"),
        asks(
            kind,
            guided + "braces = [{ brace = x from = a to = a every = 6 }]",
            "brace",
            "x",
            "braces",
            0,
            "brace"),
        asks(
            kind,
            guided + "braces = [{ brace = x joint = y from = a to = a every = 6 }]",
            "brace",
            "y",
            "braces",
            0,
            "joint"));
  }

  private static Stream<Case> tunnels() {
    var kind = StructureType.Kind.TUNNEL;
    String guided = LINED + "guides = [{ name = a side = both across = 1 up = 2 }] ";
    return Stream.of(
        asks(
            kind,
            LINED + "guides = [{ name = a side = right part = rib }]",
            "role",
            "rib",
            "guides",
            0,
            "part"),
        asks(
            kind,
            "lining = [{ part = stone }, { part = slate where = floor }]",
            "role",
            "slate",
            "lining",
            1,
            "part"),
        asks(kind, LINED + "rib = hoop", "role", "hoop", "rib"),
        asks(
            kind,
            guided + "sections = [{ part = bulb follows = a }]",
            "role",
            "bulb",
            "sections",
            0,
            "part"),
        asks(kind, LINED + "portal = arch", "role", "arch", "portal"),
        asks(kind, LINED + "portal_section = gone", "section", "gone", "portal_section"),
        // Without a portal of its own it takes the first layer's, also where the lining is drawn.
        drawn("ring", asks(kind, LINED, "role", "stone", "portal")),
        drawn("gone", asks(kind, LINED, "section", "gone", "lining")),
        asks(
            kind,
            guided + "sections = [{ section = s follows = a }]",
            "section",
            "s",
            "sections",
            0,
            "section"),
        asks(
            kind,
            guided + "braces = [{ brace = x from = a to = a every = 6 }]",
            "brace",
            "x",
            "braces",
            0,
            "brace"),
        asks(
            kind,
            guided + "braces = [{ brace = x joint = y from = a to = a every = 6 }]",
            "brace",
            "y",
            "braces",
            0,
            "joint"));
  }

  static Stream<Arguments> names() {
    return Stream.of(bridges(), walls(), tunnels()).flatMap(cases -> cases).map(Arguments::of);
  }

  @ParameterizedTest
  @MethodSource("names")
  void aNameTheKitLacksStopsBeforeAnythingIsLaid(Case asked) {
    String word =
        switch (asked.kind()) {
          case BRIDGE -> "bridge_type";
          case WALL -> "wall_type";
          case TUNNEL -> "tunnel_type";
        };
    var types = TypeText.read(word + " t { " + asked.members() + " }");
    var type = StructureType.read(TypeSite.problem(types), T, asked.kind());
    var request =
        new TypeRequest(
            TypeSite.straight(24),
            TypeSite.engine(),
            TypeSite.kit(asked.lacks()),
            untouched(),
            TypeSite.ROLES,
            asked.kind() == StructureType.Kind.BRIDGE
                ? TypeDeck.section(new Name("deck_5"))
                : TypeDeck.none(),
            new TypeRequest.Choices(
                OptionalLong.empty(),
                Optional.empty(),
                OptionalLong.empty(),
                OptionalLong.empty(),
                OptionalLong.empty(),
                asked.lining().map(Name::new)));

    Refusal refusal = assertThrows(Refusal.class, () -> TypeLayout.lay(type, request));

    assertEquals("The type t cannot be laid out: " + asked.cause() + ".", refusal.getMessage());
    assertEquals(Optional.of(asked.subject()), refusal.stopped().stops().getFirst().subject());
  }

  /// Ground that fails the test when it is asked anything.
  private static Ground untouched() {
    return (Ground)
        java.lang.reflect.Proxy.newProxyInstance(
            Ground.class.getClassLoader(),
            new Class<?>[] {Ground.class},
            (_, method, _) -> {
              throw new AssertionError("the ground was asked: " + method.getName());
            });
  }
}
