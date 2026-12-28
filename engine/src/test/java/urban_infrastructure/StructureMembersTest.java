package urban_infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.MemberPresentation.Declaration;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.read.Read;
import org.junit.jupiter.api.Test;

final class StructureMembersTest {
  private static final String KIT = "urban_infrastructure:kits/plain_stone.aekit";
  private static final String TYPE = "std_piers";
  private static final Name KIND = new Name("test_structure");

  @Test
  void declaresTheMembersOfAStructureAsOptionalAndTheSolvedFileLast() {
    List<Member> members = StructureMembers.members(StructureMembers.declarations(KIT, TYPE));

    assertEquals(
        List.of(
            "path",
            "radius",
            "carries",
            "from",
            "to",
            "from_at",
            "to_at",
            "max_grade",
            "keep",
            "type",
            "kit",
            "section",
            "remove",
            "solved"),
        members.stream().map(member -> member.name().text()).toList());
    for (Member member : members) {
      assertEquals(Member.Presence.OPTIONAL, member.presence(), member.name().text());
    }
    assertEquals(
        List.of(
            Member.Type.POSITIONS,
            Member.Type.INTEGERS,
            Member.Type.ELEMENT,
            Member.Type.INTEGER,
            Member.Type.INTEGER,
            Member.Type.INTEGERS,
            Member.Type.INTEGERS,
            Member.Type.NUMBER,
            Member.Type.RECORDS,
            Member.Type.ELEMENT,
            Member.Type.DATA_FILE,
            Member.Type.NAME,
            Member.Type.CHOICE,
            Member.Type.DATA_FILE),
        members.stream().map(Member::type).toList());
    assertEquals(Member.DataFileKind.KIT, members.get(10).dataFileKind());
    assertEquals(List.of("no", "yes"), members.get(12).choices());
    assertEquals(Member.DataFileKind.SOLVED, members.get(13).dataFileKind());
    assertEquals(Member.LocalNames.Use.OPEN, members.get(11).names().orElseThrow().use());
    assertEquals(List.of(new Member(new Name("box"), Member.Type.BOX)), members.get(8).fields());
    assertEquals(new Read.OfDigest(new Name("carries")), StructureMembers.CARRIED);
    assertEquals(new Read.OfDigest(new Name("type")), StructureMembers.TYPED);
  }

  @Test
  void showsALabelAndHelpForEveryMemberADesignCanWrite() {
    for (Declaration declaration : StructureMembers.declarations(KIT, TYPE)) {
      MemberPresentation facts = declaration.facts();
      String name = declaration.member().name().text();

      assertTrue(facts.label().isPresent(), name);
      assertTrue(facts.description().isPresent(), name);
    }
  }

  @Test
  void showsTheUnitsAndRangesAndTheDefaultsOfTheGradeTheTypeAndTheKit() {
    assertEquals(
        List.of("blocks", "0", "33554432"),
        List.of(unit("radius"), bound("radius", true), bound("radius", false)));
    assertEquals(
        List.of("stations", "0", "1048575"),
        List.of(unit("from"), bound("from", true), bound("from", false)));
    assertEquals(
        List.of("stations", "0", "1048575"),
        List.of(unit("to"), bound("to", true), bound("to", false)));
    assertEquals(List.of("blocks", "blocks"), List.of(unit("from_at"), unit("to_at")));
    assertEquals(Optional.empty(), facts("from_at").minimum());
    assertEquals(
        Optional.of(new MemberPresentation.NumberValue(new Rational(1, 6))),
        facts("max_grade").defaultValue());
    assertEquals(
        Optional.of(new MemberPresentation.NumberValue(new Rational(0, 1))),
        facts("max_grade").minimum());
    assertEquals(
        Optional.of(new MemberPresentation.DataFileValue(KIT)), facts("kit").defaultValue());
    assertEquals(
        Optional.of(new MemberPresentation.ElementValue(new Name("std_piers"))),
        facts("type").defaultValue());
  }

  @Test
  void namesForEachKindOfStructureATypeThatTheLibraryHas() throws IOException {
    // Another default changes every structure that names no type.
    assertEquals("std_piers", StructureMembers.BRIDGE_TYPE.toString());
    assertEquals("std_retaining", StructureMembers.WALL_TYPE.toString());
    assertEquals("std_bored", StructureMembers.TUNNEL_TYPE.toString());
    assertEquals("std_sewer", StructureMembers.CONDUIT_TYPE.toString());

    assertLibraryHas("bridges.ae", "bridge_type std_piers");
    assertLibraryHas("walls.ae", "wall_type std_retaining");
    assertLibraryHas("tunnels.ae", "tunnel_type std_bored");
    assertLibraryHas("locks.ae", "lock_type " + Lock.LOCK_TYPE);
    assertLibraryHas("culverts.ae", "culvert_type " + Culvert.CULVERT_TYPE);
    assertLibraryHas("weirs.ae", "weir_type " + Weir.WEIR_TYPE);
    assertLibraryHas("conduits.ae", "tunnel_type std_sewer");
  }

  private static void assertLibraryHas(String file, String heading) throws IOException {
    String text = Files.readString(Path.of("library", file));

    assertTrue(text.contains("\n" + heading + " {\n"), file + " has no " + heading);
  }

  @Test
  void solvesFromItsOwnMembersTheTypeTheCarriedElementAndTheKit() {
    SolvedInputs inputs = StructureMembers.inputs(KIND, structure(true));

    assertEquals(KIND, inputs.kind());
    assertEquals(digest(1), inputs.own());
    assertEquals(3, inputs.size());
    assertEquals(new Name("type"), inputs.member(0));
    assertEquals(digest(4), inputs.digest(0));
    assertEquals(new Name("carries"), inputs.member(1));
    assertEquals(digest(2), inputs.digest(1));
    assertEquals(new Name("kit"), inputs.member(2));
    assertEquals(digest(3), inputs.digest(2));
  }

  /// A type, a kit or a carried element that is broken or gone is not asked for, so that it does
  /// not keep the structure in the world.
  @Test
  void solvesAStructureThatIsTakenOutFromItsOwnMembersAlone() {
    Element removed = structure(true, true);

    for (SolvedInputs inputs :
        List.of(
            StructureMembers.inputs(KIND, removed),
            Bridge.inputs(removed),
            Tunnel.inputs(removed),
            Lock.inputs(removed),
            Weir.inputs(removed),
            Fixtures.inputs(removed))) {
      assertEquals(digest(1), inputs.own(), inputs.kind().text());
      assertEquals(0, inputs.size(), inputs.kind().text());
    }
  }

  @Test
  void takesOutOnlyAStructureThatSaysYes() {
    assertTrue(StructureMembers.removed(structure(true, true)));
    assertFalse(StructureMembers.removed(structure(true, false)));
    assertFalse(StructureMembers.removed(structure(false, false)));
  }

  @Test
  void theFixturesFormDescribesBothDefaultsAndKeepsRoadWithinAvailable() {
    var declarations = Fixtures.kind().presentation().members();
    MemberPresentation faces =
        declarations.stream()
            .filter(declaration -> declaration.member().equals(Fixtures.FACES))
            .findFirst()
            .orElseThrow()
            .facts();
    MemberPresentation within =
        declarations.stream()
            .filter(declaration -> declaration.member().equals(Fixtures.ROAD_WITHIN))
            .findFirst()
            .orElseThrow()
            .facts();

    assertTrue(faces.defaultValue().isEmpty());
    String description = faces.description().orElseThrow();
    assertTrue(description.contains("road at a slot of a host with a roadway"), description);
    assertTrue(description.contains("line elsewhere"), description);
    assertTrue(within.appliesWhen().isEmpty());
  }

  @Test
  void saysThatAWallDoesNotReadItsSection() {
    var section =
        Wall.kind().presentation().members().stream()
            .filter(declaration -> declaration.member().name().equals(new Name("section")))
            .findFirst()
            .orElseThrow();

    assertEquals(
        "A wall does not read it: its type gives its cross-section.",
        section.facts().description().orElseThrow());
  }

  @Test
  void solvesAWallAsEveryStructureUnderItsOwnKind() {
    assertEquals(new Name("wall"), Wall.inputs(structure(true)).kind());
  }

  /// The solver reads the place of a word, so the words of a wall are in this order, as its type's
  /// are.
  @Test
  void theWordsOfAWallAreInTheOrderThatItsSolverReads() {
    assertEquals(List.of("crest", "line"), Wall.TOP.choices());
    assertEquals(List.of("none", "back"), Wall.FACES.choices());
    assertEquals(List.of("nothing", "water"), Wall.HOLDS.choices());
  }

  @Test
  void asksForNoCarriedDigestOfAStructureOnAPathOfItsOwn() {
    SolvedInputs inputs = StructureMembers.inputs(KIND, structure(false));

    assertEquals(2, inputs.size());
    assertEquals(new Name("type"), inputs.member(0));
    assertEquals(new Name("kit"), inputs.member(1));
  }

  @Test
  void asksForASolveWhenNothingIsSolved() {
    var refusal =
        assertThrows(LoweringRefusal.class, () -> StructureMembers.solvedFile(structure(false)));

    assertEquals("missing_solution", refusal.getMessage());
  }

  /// An element with nothing solved, whose digests are told apart by their bytes.
  private static Element structure(boolean carries) {
    return structure(carries, false);
  }

  /// The same element, which writes `remove = yes` where it is removed.
  private static Element structure(boolean carries, boolean removed) {
    return (Element)
        Proxy.newProxyInstance(
            Element.class.getClassLoader(),
            new Class<?>[] {Element.class},
            (_, method, arguments) ->
                switch (method.getName()) {
                  case "has" -> ((Name) arguments[0]).text().equals("remove") ? removed : carries;
                  case "choice" -> 1;
                  case "digest" -> digest(1);
                  case "digestOf" -> digest(((Name) arguments[0]).text().equals("type") ? 4 : 2);
                  case "dataFileDigest" -> digest(3);
                  case "dataFile" -> throw new IllegalStateException("nothing is solved");
                  default -> throw new AssertionError(method.getName());
                });
  }

  private static ByteBuffer digest(int octet) {
    return ByteBuffer.wrap(new byte[] {(byte) octet});
  }

  private static MemberPresentation facts(String member) {
    var found = new ArrayList<MemberPresentation>();
    for (Declaration declaration : StructureMembers.declarations(KIT, TYPE)) {
      if (declaration.member().name().text().equals(member)) {
        found.add(declaration.facts());
      }
    }
    assertEquals(1, found.size(), member);
    return found.getFirst();
  }

  private static String unit(String member) {
    return facts(member).unit().orElseThrow();
  }

  private static String bound(String member, boolean lower) {
    var bound = lower ? facts(member).minimum() : facts(member).maximum();
    return Long.toString(((MemberPresentation.IntegerValue) bound.orElseThrow()).value());
  }
}
