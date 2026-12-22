package urban_infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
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
  private static final Name KIND = new Name("test_structure");

  @Test
  void declaresTheMembersOfAStructureAsOptionalAndTheSolvedFileLast() {
    List<Member> members = StructureMembers.members(StructureMembers.declarations(KIT));

    assertEquals(
        List.of(
            "path",
            "radius",
            "carries",
            "from",
            "to",
            "max_grade",
            "keep",
            "kit",
            "section",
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
            Member.Type.NUMBER,
            Member.Type.RECORDS,
            Member.Type.DATA_FILE,
            Member.Type.NAME,
            Member.Type.DATA_FILE),
        members.stream().map(Member::type).toList());
    assertEquals(Member.DataFileKind.KIT, members.get(7).dataFileKind());
    assertEquals(Member.DataFileKind.SOLVED, members.get(9).dataFileKind());
    assertEquals(Member.LocalNames.Use.OPEN, members.get(8).names().orElseThrow().use());
    assertEquals(List.of(new Member(new Name("box"), Member.Type.BOX)), members.get(6).fields());
    assertEquals(new Read.OfDigest(new Name("carries")), StructureMembers.CARRIED);
  }

  @Test
  void showsALabelAndHelpForEveryMemberADesignCanWrite() {
    for (Declaration declaration : StructureMembers.declarations(KIT)) {
      MemberPresentation facts = declaration.facts();
      String name = declaration.member().name().text();

      assertTrue(facts.label().isPresent(), name);
      assertTrue(facts.description().isPresent(), name);
    }
  }

  @Test
  void showsTheUnitsAndRangesAndTheDefaultsOfTheGradeAndTheKit() {
    assertEquals(
        List.of("blocks", "0", "33554432"),
        List.of(unit("radius"), bound("radius", true), bound("radius", false)));
    assertEquals(
        List.of("stations", "0", "1048575"),
        List.of(unit("from"), bound("from", true), bound("from", false)));
    assertEquals(
        List.of("stations", "0", "1048575"),
        List.of(unit("to"), bound("to", true), bound("to", false)));
    assertEquals(
        Optional.of(new MemberPresentation.NumberValue(new Rational(1, 6))),
        facts("max_grade").defaultValue());
    assertEquals(
        Optional.of(new MemberPresentation.NumberValue(new Rational(0, 1))),
        facts("max_grade").minimum());
    assertEquals(
        Optional.of(new MemberPresentation.DataFileValue(KIT)), facts("kit").defaultValue());
  }

  @Test
  void solvesFromItsOwnMembersTheCarriedElementAndTheKit() {
    SolvedInputs inputs = StructureMembers.inputs(KIND, structure(true));

    assertEquals(KIND, inputs.kind());
    assertEquals(digest(1), inputs.own());
    assertEquals(2, inputs.size());
    assertEquals(new Name("carries"), inputs.member(0));
    assertEquals(digest(2), inputs.digest(0));
    assertEquals(new Name("kit"), inputs.member(1));
    assertEquals(digest(3), inputs.digest(1));
  }

  @Test
  void asksForNoCarriedDigestOfAStructureOnAPathOfItsOwn() {
    SolvedInputs inputs = StructureMembers.inputs(KIND, structure(false));

    assertEquals(1, inputs.size());
    assertEquals(new Name("kit"), inputs.member(0));
  }

  @Test
  void asksForASolveWhenNothingIsSolved() {
    var refusal =
        assertThrows(LoweringRefusal.class, () -> StructureMembers.solvedFile(structure(false)));

    assertEquals("missing_solution", refusal.getMessage());
  }

  /// An element with nothing solved, whose digests are told apart by their bytes.
  private static Element structure(boolean carries) {
    return (Element)
        Proxy.newProxyInstance(
            Element.class.getClassLoader(),
            new Class<?>[] {Element.class},
            (_, method, _) ->
                switch (method.getName()) {
                  case "has" -> carries;
                  case "digest" -> digest(1);
                  case "digestOf" -> digest(2);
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
    for (Declaration declaration : StructureMembers.declarations(KIT)) {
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
