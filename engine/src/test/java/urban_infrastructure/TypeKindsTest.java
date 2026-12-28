package urban_infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Member.LocalNames.Use;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.MemberPresentation.Declaration;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.junit.jupiter.api.Test;

/// Holds the type kinds to the tables of `docs/types.md`, which are the contract: the members and
/// fields in order, and the type, range and default of each.
final class TypeKindsTest {
  private static final Pattern WORD = Pattern.compile("`([a-z_]+)`");
  private static final Pattern RANGE = Pattern.compile("(-?\\d+) to (?:(-?\\d+)|`every`)");

  /// A row of a table for one member. A row that names several is split into one for each.
  private record Row(String name, String type, String written) {}

  @Test
  void bridgeTypeIsAsItsTablesSay() throws IOException {
    ElementKind kind = TypeKinds.bridge();

    assertKind(kind, "bridge_type", table("Bridge types"));
    assertFields(kind, "supports", table("Supports"));
    assertFields(kind, "guides", table("Guides"), "deck", "soffit");
    assertFields(kind, "braces", table("Braces"));
    assertFields(kind, "sections", table("Sections"));
    assertSharedRecords(kind);
  }

  @Test
  void wallTypeIsAsItsTablesSayWithoutWhatOnlyABridgeHas() throws IOException {
    ElementKind kind = TypeKinds.wall();

    assertKind(kind, "wall_type", table("Wall types"));
    assertFields(kind, "courses", table("Courses"));
    assertFields(
        kind,
        "supports",
        without(table("Supports"), "cap", "cap_deep", "cap_out", "bearing", "down"));
    assertFields(kind, "guides", without(table("Guides"), "over"), "top", "foot");
    assertFields(kind, "braces", without(table("Braces"), "clear_over_deck"));
    assertFields(kind, "sections", without(table("Sections"), "into_deck"));
    assertSharedRecords(kind);
  }

  @Test
  void tunnelTypeIsAsItsTablesSayWithoutWhatOnlyABridgeHas() throws IOException {
    ElementKind kind = TypeKinds.tunnel();

    assertKind(kind, "tunnel_type", tunnelRows());
    assertFields(kind, "lining", table("Lining"));
    assertFields(kind, "guides", without(table("Guides"), "over"), "floor", "crown");
    assertFields(kind, "braces", without(table("Braces"), "clear_over_deck"));
    assertFields(kind, "sections", without(table("Sections"), "into_deck"));
    assertSharedRecords(kind);
  }

  /// The members of a tunnel type: those of its table, and before the records it shares with a
  /// bridge those that only a conduit reads.
  private static List<Row> tunnelRows() throws IOException {
    var rows = new ArrayList<>(table("Tunnel types"));
    List<String> own = List.of("section", "shaft_size", "shaft_cover", "ladder");
    rows.addAll(
        rows.stream().map(Row::name).toList().indexOf("guides"),
        table("Conduit types").stream().filter(row -> own.contains(row.name())).toList());
    return rows;
  }

  @Test
  void lockTypeIsAsItsTableSays() throws IOException {
    assertKind(LockType.kind(), "lock_type", table("Lock types"));
  }

  @Test
  void weirTypeIsAsItsTableSays() throws IOException {
    assertKind(WeirType.kind(), "weir_type", table("Weir types"));
  }

  @Test
  void tunnelHelpNeverSpeaksOfTheSupportsATunnelCannotHave() {
    for (Declaration declaration : TypeKinds.tunnel().presentation().members()) {
      assertNoSupport(declaration);
      declaration.fields().forEach(TypeKindsTest::assertNoSupport);
    }
  }

  private static void assertNoSupport(Declaration declaration) {
    String help = declaration.facts().description().orElseThrow();
    assertFalse(help.contains("support"), help);
  }

  private static void assertKind(ElementKind kind, String name, List<Row> rows) {
    assertEquals(new Name(name), kind.name());
    assertTrue(kind.dataOnly());
    List<Declaration> shown = kind.presentation().members();
    assertEquals(kind.members(), shown.stream().map(Declaration::member).toList());
    assertRows(name, rows, shown);

    var groups = kind.presentation().groups().stream().map(group -> Optional.of(group.id()));
    var used = shown.stream().map(declaration -> declaration.facts().group()).distinct();
    assertEquals(
        groups.sorted(TypeKindsTest::byText).toList(), used.sorted(TypeKindsTest::byText).toList());
  }

  private static int byText(Optional<Name> one, Optional<Name> other) {
    return one.orElseThrow().text().compareTo(other.orElseThrow().text());
  }

  private static void assertSharedRecords(ElementKind kind) throws IOException {
    assertFields(kind, "points", table("Points"));
    assertFields(kind, "slots", table("Slots"));
  }

  /// @param bases the words of a guide's `base` in this kind, the first of them its default, which
  ///   the table leaves to the text
  private static void assertFields(
      ElementKind kind, String member, List<Row> rows, String... bases) {
    Declaration records =
        kind.presentation().members().stream()
            .filter(declaration -> declaration.member().name().text().equals(member))
            .findFirst()
            .orElseThrow();
    assertEquals(
        records.member().fields(), records.fields().stream().map(Declaration::member).toList());
    assertTrue(records.facts().singular().isPresent(), member);

    var expected = new ArrayList<Row>();
    for (Row row : rows) {
      expected.add(
          row.name().equals("base")
              ? new Row("base", "`" + String.join("`, `", bases) + "`", "`" + bases[0] + "`")
              : row);
    }
    assertRows(kind.name().text() + "." + member, expected, records.fields());
  }

  private static void assertRows(String at, List<Row> rows, List<Declaration> declarations) {
    assertEquals(
        rows.stream().map(Row::name).toList(),
        declarations.stream().map(declaration -> declaration.member().name().text()).toList(),
        at);
    for (int i = 0; i < rows.size(); i++) {
      String place = at + "." + rows.get(i).name();
      assertType(place, rows.get(i).type(), declarations.get(i));
      assertDefault(place, rows.get(i), declarations.get(i));
      assertTrue(declarations.get(i).facts().label().isPresent(), place);
      assertTrue(declarations.get(i).facts().description().isPresent(), place);
    }
  }

  private static void assertType(String at, String type, Declaration declaration) {
    Member member = declaration.member();
    MemberPresentation facts = declaration.facts();
    if (type.startsWith("Integer") || type.startsWith("Number")) {
      boolean integer = type.startsWith("Integer");
      assertEquals(integer ? Member.Type.INTEGER : Member.Type.NUMBER, member.type(), at);
      Matcher range = RANGE.matcher(type);
      // Where the table's range ends at another field, that field's own limit is the most.
      long maximum = 4096;
      assertTrue(range.find(), at);
      if (range.group(2) != null) {
        maximum = Long.parseLong(range.group(2));
      }
      assertEquals(
          Optional.of(scalar(Long.parseLong(range.group(1)), integer)), facts.minimum(), at);
      assertEquals(Optional.of(scalar(maximum, integer)), facts.maximum(), at);
    } else if (type.startsWith("Records")) {
      assertEquals(Member.Type.RECORDS, member.type(), at);
    } else if (type.endsWith(", kit")) {
      assertName(at, member, type.substring(0, type.indexOf(',')), Use.OPEN);
    } else if (type.startsWith("Name, defines")) {
      assertName(at, member, words(type).getFirst(), Use.DEFINES);
    } else if (type.startsWith("Name, refers to")) {
      assertName(at, member, words(type).getFirst(), Use.REFERS);
    } else {
      assertEquals(Member.Type.CHOICE, member.type(), at);
      assertEquals(words(type), member.choices(), at);
      assertEquals(
          words(type), facts.choices().stream().map(MemberPresentation.Choice::word).toList(), at);
    }
  }

  private static void assertName(String at, Member member, String scope, Use use) {
    assertEquals(Member.Type.NAME, member.type(), at);
    Member.LocalNames names = member.names().orElseThrow();
    assertEquals(new Name(scope.toLowerCase(java.util.Locale.ROOT)), names.scope(), at);
    assertEquals(use, names.use(), at);
  }

  /// A default the Engine can fill in is a plain number or one of the member's words. The others
  /// depend on something else, so the declaration has none and its help says what happens.
  private static void assertDefault(String at, Row row, Declaration declaration) {
    Member member = declaration.member();
    boolean required = row.written().equals("Required");
    assertEquals(
        required ? Member.Presence.REQUIRED : Member.Presence.OPTIONAL, member.presence(), at);

    Optional<MemberPresentation.Scalar> expected = Optional.empty();
    if (row.written().matches("-?\\d+")) {
      expected =
          Optional.of(scalar(Long.parseLong(row.written()), member.type() == Member.Type.INTEGER));
    } else if (member.type() == Member.Type.CHOICE && row.written().startsWith("`")) {
      expected = Optional.of(new MemberPresentation.ChoiceValue(words(row.written()).getFirst()));
    }
    assertEquals(expected, declaration.facts().defaultValue(), at);
  }

  private static MemberPresentation.Scalar scalar(long value, boolean integer) {
    return integer
        ? new MemberPresentation.IntegerValue(value)
        : new MemberPresentation.NumberValue(new Rational(value, 1));
  }

  private static List<String> words(String cell) {
    return WORD.matcher(cell).results().map(result -> result.group(1)).toList();
  }

  private static List<Row> without(List<Row> rows, String... names) {
    List<String> left = List.of(names);
    assertTrue(rows.stream().map(Row::name).toList().containsAll(left));
    return rows.stream().filter(row -> !left.contains(row.name())).toList();
  }

  /// The rows of the first table under a heading.
  private static List<Row> table(String heading) throws IOException {
    List<String> lines = Files.readAllLines(Path.of("docs/types.md"));
    var rows = new ArrayList<Row>();
    int at = 0;
    while (!lines.get(at).matches("#+ " + heading)) {
      at++;
    }
    while (!lines.get(at).startsWith("| ---")) {
      at++;
    }
    for (at++; lines.get(at).startsWith("|"); at++) {
      String[] cells = lines.get(at).split("\\|", -1);
      List<String> names = words(cells[1]);
      List<String> defaults = List.of(cells[3].strip().split(", | and ", -1));
      for (int i = 0; i < names.size(); i++) {
        String written = defaults.size() == names.size() ? defaults.get(i) : cells[3].strip();
        rows.add(new Row(names.get(i), cells[2].strip(), written));
      }
    }
    assertFalse(rows.isEmpty(), heading);
    return rows;
  }
}
