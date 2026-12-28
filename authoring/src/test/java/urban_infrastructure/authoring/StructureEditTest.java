package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.StructureMembers;

final class StructureEditTest {
  private static final Name NAME = new Name("gorge_crossing");
  private static final Edit CARRIES =
      Edit.word(StructureMembers.CARRIES.name(), new Name("east_road"));
  private static final Edit PART = new Edit(new Name("part"), "bollard");
  private static final List<Position> PATH =
      List.of(new Position(1, -40, 2), new Position(20, -40, 2));

  @Test
  void writesTheKindAndOnlyWhatTheCallerGives() {
    List<Edit> members =
        List.of(CARRIES, new Edit(new Name("from"), "12"), new Edit(new Name("to"), "40"));

    DesignEdit.NewElement made = StructureEdit.of(StructureEdit.Kind.BRIDGE, NAME, members);

    assertEquals(
        new DesignEdit.NewElement(
            "urban_infrastructure", new Name("bridge"), NAME, members, Optional.empty()),
        made);
  }

  @Test
  void writesAPathBeforeTheOtherMembers() {
    DesignEdit.NewElement made =
        StructureEdit.of(StructureEdit.Kind.FIXTURES, new Name("posts"), PATH, List.of(PART));

    assertEquals(new Name("fixtures"), made.kind());
    assertEquals(
        List.of(new Edit(new Name("path"), "[[1, -40, 2], [20, -40, 2]]"), PART), made.members());
  }

  @Test
  void writesAWallThatCarriesAndTheMembersOfItsOwnKind() {
    List<Edit> members = List.of(CARRIES, new Edit(new Name("faces"), "back"));

    DesignEdit.NewElement made = StructureEdit.of(StructureEdit.Kind.WALL, NAME, members);

    assertEquals(new Name("wall"), made.kind());
    assertEquals(members, made.members());
  }

  @Test
  void writesATunnelOnAPathOfItsOwn() {
    List<Edit> members = List.of(new Edit(new Name("clear_width"), "5"));

    DesignEdit.NewElement made = StructureEdit.of(StructureEdit.Kind.TUNNEL, NAME, PATH, members);

    assertEquals(new Name("tunnel"), made.kind());
    assertEquals(
        List.of(new Edit(new Name("path"), "[[1, -40, 2], [20, -40, 2]]"), members.getFirst()),
        made.members());
  }

  @Test
  void writesAConduitAndTheMembersOfItsOwnKind() {
    List<Edit> members =
        List.of(new Edit(new Name("shafts"), "[8, 64]"), new Edit(new Name("drain"), "yes"));

    DesignEdit.NewElement made = StructureEdit.of(StructureEdit.Kind.CONDUIT, NAME, PATH, members);

    assertEquals(new Name("conduit"), made.kind());
    assertEquals(members, made.members().subList(1, made.members().size()));
  }

  /// Each kind of structure reads its line with `StructureLine.read`, which takes one of the two.
  @Test
  void holdsAWallATunnelAndAConduitToOneLine() {
    for (var kind :
        List.of(StructureEdit.Kind.WALL, StructureEdit.Kind.TUNNEL, StructureEdit.Kind.CONDUIT)) {
      String described = "The " + kind.name().toLowerCase(Locale.ROOT) + " gorge_crossing ";
      assertRefused(
          described + "has no line. Give it a path, or name in carries the element it follows.",
          kind,
          List.of());
      IllegalArgumentException both =
          assertThrows(
              IllegalArgumentException.class,
              () -> StructureEdit.of(kind, NAME, PATH, List.of(CARRIES)));
      assertEquals(
          described + "gives both a path and carries. Give one of them.", both.getMessage());
    }
  }

  @Test
  void refusesAMemberOfAnotherKindOfStructure() {
    assertRefused(
        "The wall gorge_crossing gives clear_width, and a wall element has no such member.",
        StructureEdit.Kind.WALL,
        List.of(CARRIES, new Edit(new Name("clear_width"), "5")));
    assertRefused(
        "The tunnel gorge_crossing gives faces, and a tunnel element has no such member.",
        StructureEdit.Kind.TUNNEL,
        List.of(CARRIES, new Edit(new Name("faces"), "back")));
    assertRefused(
        "The conduit gorge_crossing gives faces, and a conduit element has no such member.",
        StructureEdit.Kind.CONDUIT,
        List.of(CARRIES, new Edit(new Name("faces"), "back")));
  }

  @Test
  void refusesAMemberTheKindDoesNotHave() {
    assertRefused(
        "The bridge gorge_crossing gives lanes, and a bridge element has no such member.",
        StructureEdit.Kind.BRIDGE,
        List.of(CARRIES, new Edit(new Name("lanes"), "2")));
  }

  @Test
  void refusesAMemberTheSolverWrites() {
    assertRefused(
        "The bridge gorge_crossing gives solved, which its solver writes. Leave it out.",
        StructureEdit.Kind.BRIDGE,
        List.of(CARRIES, new Edit(new Name("solved"), "\"a.bin\"")));
    assertRefused(
        "The bridge gorge_crossing gives formation, which its solver writes. Leave it out.",
        StructureEdit.Kind.BRIDGE,
        List.of(CARRIES, new Edit(new Name("formation"), "\"a.bin\"")));
  }

  @Test
  void refusesTwoValuesForOneMember() {
    assertRefused(
        "The bridge gorge_crossing gives two values for carries. Give each member once.",
        StructureEdit.Kind.BRIDGE,
        List.of(CARRIES, CARRIES));
  }

  @Test
  void refusesAMemberTheKindNeeds() {
    assertRefused(
        "The fixtures gorge_crossing gives no part, which a fixtures element needs.",
        StructureEdit.Kind.FIXTURES,
        List.of(CARRIES));
  }

  @Test
  void refusesAStructureWithNoLine() {
    assertRefused(
        "The bridge gorge_crossing has no line. Give it a path, or name in carries the element it"
            + " follows.",
        StructureEdit.Kind.BRIDGE,
        List.of());
  }

  @Test
  void refusesAPathBesideCarries() {
    IllegalArgumentException refused =
        assertThrows(
            IllegalArgumentException.class,
            () -> StructureEdit.of(StructureEdit.Kind.BRIDGE, NAME, PATH, List.of(CARRIES)));

    assertEquals(
        "The bridge gorge_crossing gives both a path and carries. Give one of them.",
        refused.getMessage());
  }

  @Test
  void refusesAPathGivenAsAMember() {
    assertRefused(
        "The bridge gorge_crossing gives path as a member. Pass its corners to"
            + " of(kind, name, path, members).",
        StructureEdit.Kind.BRIDGE,
        List.of(new Edit(new Name("path"), "[[1, 0, 2], [3, 0, 2]]")));
  }

  @Test
  void refusesAPathOfFewerThanTwoCorners() {
    for (int corners = 0; corners < 2; corners++) {
      List<Position> path = PATH.subList(0, corners);
      IllegalArgumentException refused =
          assertThrows(
              IllegalArgumentException.class,
              () -> StructureEdit.of(StructureEdit.Kind.BRIDGE, NAME, path, List.of()));

      assertEquals(
          "The bridge gorge_crossing has a path of "
              + corners
              + (corners == 1 ? " corner" : " corners")
              + ", and a line needs 2 or more.",
          refused.getMessage());
    }
  }

  private static void assertRefused(String message, StructureEdit.Kind kind, List<Edit> members) {
    IllegalArgumentException refused =
        assertThrows(IllegalArgumentException.class, () -> StructureEdit.of(kind, NAME, members));

    assertEquals(message, refused.getMessage());
  }
}
