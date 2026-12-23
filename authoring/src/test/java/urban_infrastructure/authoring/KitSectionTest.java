package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// A section of the kit is asked for at each station, with the way the line runs there and the rise
/// and run of its leg, so that the Engine turns its blocks and picks the blocks of its braces.
final class KitSectionTest {
  private static final Position START = new Position(0, 64, 0);

  private static final String GUIDED =
      "abutment = stone guides = [{ name = a up = 4 }]"
          + " sections = [{ section = turned follows = a }]";

  @Test
  void aSectionIsBuiltForTheHeadingOfEachStation() {
    StructureLine bend =
        TypeSite.line(
            List.of(START, new Position(20, 64, 0), new Position(20, 64, 20)), List.of(0L, 0L, 0L));

    TypeLayout layout = lay(bend, TypeDeck.section(new Name("turned")));

    // The deck at the height of the line and the section 4 above it.
    assertEquals(List.of("turned_east_0_1", "turned_east_0_1"), built(layout, 5));
    assertEquals(List.of("turned_south_0_1", "turned_south_0_1"), built(layout, 30));
  }

  @Test
  void aSectionIsBuiltForTheRiseAndRunOfItsLeg() {
    StructureLine climb =
        TypeSite.line(
            List.of(START, new Position(20, 64, 0), new Position(40, 74, 0)), List.of(0L, 0L, 0L));

    TypeLayout layout = lay(climb, TypeDeck.section(new Name("turned")));

    assertEquals(List.of("turned_east_0_20", "turned_east_0_20"), built(layout, 10));
    // The station of a corner is on the leg that ends there.
    assertEquals(List.of("turned_east_0_20", "turned_east_0_20"), built(layout, 20));
    assertEquals(List.of("turned_east_10_20", "turned_east_10_20"), built(layout, 21));
  }

  /// A lining of the kit that is only a floor leaves the sides and the roof of a tunnel to be
  /// closed, each cell with the block of the section as it is built where the cell is.
  @Test
  void theCellsThatCloseADrawnLiningAreTurnedWithTheLine() {
    StructureLine bend =
        TypeSite.line(
            List.of(START, new Position(20, 64, 0), new Position(20, 64, 20)), List.of(0L, 0L, 0L));
    var choices =
        new TypeRequest.Choices(
            OptionalLong.empty(),
            Optional.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            Optional.of(new Name("turned")));

    TypeLayout layout =
        lay(
            bend,
            StructureType.Kind.TUNNEL,
            "lining = [{ part = stone }] clear_width = 3 portal_form = flush",
            TypeDeck.none(),
            choices);

    // Well inside each leg, away from the bend and the mouths.
    assertEquals(List.of("turned_east_0_1"), closing(layout, at -> at.x() > 3 && at.x() < 15));
    assertEquals(List.of("turned_south_0_1"), closing(layout, at -> at.z() > 5 && at.z() < 17));
  }

  /// The blocks of the kit's section among the single cells in a part of the site.
  private static List<String> closing(TypeLayout layout, Predicate<Position> in) {
    return layout.cells().stream()
        .filter(cell -> in.test(cell.at()))
        .map(cell -> cell.part().content().block().toString())
        .map(block -> block.replaceAll(".*(turned_[a-z]+_-?\\d+_\\d+).*", "$1"))
        .distinct()
        .toList();
  }

  private static TypeLayout lay(StructureLine line, TypeDeck deck) {
    return lay(line, StructureType.Kind.BRIDGE, GUIDED, deck, TypeRequest.Choices.none());
  }

  private static TypeLayout lay(
      StructureLine line,
      StructureType.Kind kind,
      String members,
      TypeDeck deck,
      TypeRequest.Choices choices) {
    String word = kind == StructureType.Kind.BRIDGE ? "bridge_type" : "tunnel_type";
    var types = TypeText.read(word + " t { " + members + " }");
    var type = StructureType.read(TypeSite.problem(types), new Name("t"), kind);
    return TypeLayout.lay(
        type,
        new TypeRequest(
            line,
            TypeSite.engine(),
            TypeSite.kit(),
            Ground.level(40),
            TypeSite.ROLES,
            deck,
            choices));
  }

  /// The blocks of the kit's section among those a station has.
  private static List<String> built(TypeLayout layout, int station) {
    return LaidCells.sections(layout.line().sweep().keys(), station).stream()
        .map(section -> section.part().content().block().toString())
        .filter(block -> block.contains("turned"))
        .map(block -> block.replaceAll(".*(turned_[a-z]+_-?\\d+_\\d+).*", "$1"))
        .toList();
  }
}
