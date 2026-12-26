package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.TestStructure.ARCH;
import static urban_infrastructure.authoring.TestStructure.subject;

import earthworks.authoring.Refusal;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;

/// A section of the kit is asked for at each station, with the way the line runs there and the rise
/// and run of its leg, so that the Engine turns its blocks and picks the blocks of its braces.
final class KitSectionTest {
  private static final Position START = new Position(0, 64, 0);

  private static final String GUIDED =
      "abutment = stone guides = [{ name = a up = 4 }]"
          + " sections = [{ section = turned follows = a }]";

  private static final String TUNNEL =
      "lining = [{ part = stone }] clear_width = 3 portal_form = flush";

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

  @Test
  void aSectionIsBuiltForEveryWayALineCanHead() {
    StructureLine square =
        TypeSite.line(
            List.of(
                START,
                new Position(20, 64, 0),
                new Position(20, 64, 20),
                new Position(0, 64, 20),
                new Position(0, 64, 5)),
            List.of(0L, 0L, 0L, 0L, 0L));

    TypeLayout layout = lay(square, TypeDeck.section(new Name("turned")));

    assertEquals("turned_east_0_1", built(layout, 10).getFirst());
    assertEquals("turned_south_0_1", built(layout, 30).getFirst());
    assertEquals("turned_west_0_1", built(layout, 50).getFirst());
    assertEquals("turned_north_0_1", built(layout, 70).getFirst());
  }

  @Test
  void aFallingLegHasARiseBelowZero() {
    StructureLine fall =
        TypeSite.line(
            List.of(START, new Position(20, 64, 0), new Position(40, 54, 0)), List.of(0L, 0L, 0L));

    TypeLayout layout = lay(fall, TypeDeck.section(new Name("turned")));

    assertEquals("turned_east_down10_20", built(layout, 30).getFirst());
  }

  @Test
  void aLineThatClimbsAndComesBackDownHasASlopeOnEachLeg() {
    StructureLine hump =
        TypeSite.line(
            List.of(START, new Position(20, 74, 0), new Position(40, 64, 0)), List.of(0L, 0L, 0L));

    TypeLayout layout = lay(hump, TypeDeck.section(new Name("turned")));

    assertEquals("turned_east_10_20", built(layout, 10).getFirst());
    assertEquals("turned_east_down10_20", built(layout, 30).getFirst());
  }

  @Test
  void aStretchThatStartsPartwayCountsItsStationsFromTheStartOfTheLine() {
    StructureLine whole =
        TypeSite.line(
            List.of(START, new Position(20, 64, 0), new Position(20, 74, 20)), List.of(0L, 0L, 0L));

    TypeLayout layout = lay(stretch(whole, 25, 40), TypeDeck.section(new Name("turned")));

    assertEquals("turned_south_10_20", built(layout, 30).getFirst());
  }

  /// The Engine reads station 14 of this line, a cell of its arc, as south, between legs that it
  /// reads as east. A block there is not turned, and one that cannot be turned stops nothing.
  @Test
  void aCellOfAnArcThatReadsAsATurnThatIsNotThereIsNotTurned() {
    StructureLine bend =
        TypeSite.line(
            List.of(new Position(2, 64, 6), new Position(14, 64, 6), new Position(27, 64, 19)),
            List.of(0L, 3L, 0L));
    assertEquals(
        Side.SOUTH,
        new Path(bend.corners(), bend.radii(), Path.Laying.WALKED).cells(0).get(14).facing());

    TypeLayout layout = lay(bend, TypeDeck.section(new Name("turned")));
    TypeLayout partway = lay(stretch(bend, 14, 24), TypeDeck.section(new Name("turned")));

    assertEquals("turned_east_0_1", built(layout, 14).getFirst());
    assertEquals("turned_east_0_1", built(partway, 14).getFirst());
    lay(bend, TypeDeck.section(new Name("stuck")));
  }

  @Test
  void aDrawnLiningTurnsAlongTheLine() {
    TypeLayout layout =
        lay(corner(), StructureType.Kind.TUNNEL, TUNNEL, TypeDeck.none(), drawn("turned"));

    assertEquals("turned_east_0_1", built(layout, 5).getFirst());
    assertEquals("turned_south_0_1", built(layout, 30).getFirst());
  }

  @Test
  void aDeckSectionThatCannotBeTurnedStopsAtTheStationThatNeedsIt() {
    Refusal refusal =
        assertThrows(Refusal.class, () -> lay(corner(), TypeDeck.section(new Name("stuck"))));

    Stopped stopped = refusal.stopped();
    assertEquals(
        "The section stuck of the kit test (the file that kit of arch names) cannot be drawn:"
            + " cannot turn to south the block test:rail.",
        stopped.summary());
    Stop stop = stopped.stops().getFirst();
    Position station = new Position(20, 64, 1);
    assertEquals(new Box(station, station), stop.box());
    assertEquals(Optional.of(new StopSubject(TestStructure.ARCH, new Name("kit"))), stop.subject());
  }

  /// A host's line is of an element that may declare no `kit`, and the Engine fails a solve whose
  /// stop names such a member.
  @Test
  void aDeckSectionAlongAHostsLineStopsAtTheMemberThatGivesTheLine() {
    var source = new StopSubject(new Name("road"), new Name("line"));

    Refusal refusal =
        assertThrows(Refusal.class, () -> lay(from(source), TypeDeck.section(new Name("stuck"))));
    Refusal lacked = assertThrows(Refusal.class, () -> layWithout("absent", from(source)));

    assertEquals(
        "The section stuck of the kit test cannot be drawn: cannot turn to south the block"
            + " test:rail.",
        refusal.getMessage());
    assertEquals(Optional.of(source), refusal.stopped().stops().getFirst().subject());
    assertTrue(
        lacked.getMessage().startsWith("The kit test has no section absent,"), lacked.getMessage());
  }

  @Test
  void aKitOfAHostsLineIsToldWithItsPathWhereTheSolverGivesOne() {
    var source = new StopSubject(new Name("road"), new Name("line"));
    var types = TypeText.read("bridge_type t { " + GUIDED + " }");
    var type =
        StructureType.read(TypeSite.problem(types), new Name("t"), StructureType.Kind.BRIDGE);
    var lacking =
        new TypeRequest(
            from(source),
            TypeSite.engine(),
            TypeSite.kit("absent"),
            Ground.level(40),
            TypeSite.ROLES,
            TypeDeck.section(new Name("absent")),
            TypeRequest.Choices.none(),
            Optional.of("roads:kits/road.aekit"));

    Refusal refusal = assertThrows(Refusal.class, () -> TypeLayout.lay(type, lacking));

    assertTrue(
        refusal
            .getMessage()
            .startsWith("The kit test (roads:kits/road.aekit) has no section absent,"),
        refusal.getMessage());
  }

  @Test
  void aDeckSectionAlongACarriedLineStopsAtTheStructuresKit() {
    var source = new StopSubject(ARCH, new Name("carries"));

    Refusal refusal =
        assertThrows(Refusal.class, () -> lay(from(source), TypeDeck.section(new Name("stuck"))));

    assertEquals(Optional.of(subject("kit")), refusal.stopped().stops().getFirst().subject());
  }

  /// The line with a corner, as read from another member.
  private static StructureLine from(StopSubject source) {
    StructureLine whole = corner();
    return new StructureLine(
        whole.corners(),
        whole.radii(),
        whole.line(),
        whole.stations(),
        whole.first(),
        whole.last(),
        source);
  }

  @Test
  void aSectionAlongAGuideOrALiningThatCannotBeTurnedStopsAtTheMemberThatDrawsIt() {
    var type = new Name("t");
    Refusal along =
        assertThrows(
            Refusal.class,
            () ->
                lay(
                    corner(),
                    StructureType.Kind.BRIDGE,
                    GUIDED.replace("turned", "stuck"),
                    TypeDeck.section(new Name("turned")),
                    TypeRequest.Choices.none()));
    Refusal lining =
        assertThrows(
            Refusal.class,
            () ->
                lay(corner(), StructureType.Kind.TUNNEL, TUNNEL, TypeDeck.none(), drawn("stuck")));

    String cause = "section stuck of the kit cannot be drawn: cannot turn to south the block";
    assertEquals(
        "The type t cannot be laid out: record 1 of sections: " + cause + " test:rail.",
        along.getMessage());
    assertEquals(
        Optional.of(new StopSubject(type, new Name("sections"), 0, new Name("section"))),
        along.stopped().stops().getFirst().subject());
    assertEquals("The type t cannot be laid out: " + cause + " test:rail.", lining.getMessage());
    assertEquals(
        Optional.of(new StopSubject(type, new Name("lining"))),
        lining.stopped().stops().getFirst().subject());
  }

  @Test
  void aSectionThatCannotBeTurnedIsBuiltWhereTheLineHeadsEast() {
    lay(TypeSite.straight(24), TypeDeck.section(new Name("stuck")));
  }

  /// A lining of the kit that is only a floor leaves the sides and the roof of a tunnel to be
  /// closed, each cell with the block of the section as it is built where the cell is.
  @Test
  void theCellsThatCloseADrawnLiningAreTurnedWithTheLine() {
    TypeLayout layout =
        lay(corner(), StructureType.Kind.TUNNEL, TUNNEL, TypeDeck.none(), drawn("turned"));

    // Well inside each leg, away from the bend and the mouths.
    assertEquals(List.of("turned_east_0_1"), closing(layout, at -> at.x() > 3 && at.x() < 15));
    assertEquals(List.of("turned_south_0_1"), closing(layout, at -> at.z() > 5 && at.z() < 17));
  }

  /// The legs of this line run 3 blocks apart, so the cells on one side of the structure's own leg
  /// are nearer to the other.
  @Test
  void theCellsThatCloseATunnelAreTurnedByItsOwnStations() {
    StructureLine hairpin =
        TypeSite.line(
            List.of(
                START, new Position(20, 64, 0), new Position(20, 64, 3), new Position(0, 64, 3)),
            List.of(0L, 0L, 0L, 0L));

    TypeLayout layout =
        lay(
            stretch(hairpin, 0, 18),
            StructureType.Kind.TUNNEL,
            TUNNEL,
            TypeDeck.none(),
            drawn("turned"));

    assertEquals(List.of("turned_east_0_1"), closing(layout, at -> at.x() > 3 && at.x() < 15));
  }

  /// Each record draws with its own rank, so that the earlier one has a block that both reach.
  @Test
  void twoRecordsThatDrawOneSectionKeepTheirOwnRanks() {
    String twice =
        GUIDED.replace("follows = a }", "follows = a }, { section = turned follows = a up = 2 }");

    TypeLayout layout =
        lay(
            TypeSite.straight(24),
            StructureType.Kind.BRIDGE,
            twice,
            TypeDeck.section(new Name("turned")),
            TypeRequest.Choices.none());

    assertEquals(
        2,
        LaidCells.sections(layout.line().sweep().keys(), 5).stream()
            .filter(section -> section.up() > 0)
            .filter(section -> section.part().content().block().toString().contains("turned"))
            .map(section -> section.part().tag())
            .distinct()
            .count());
  }

  /// East for 20 stations and then south for 20.
  private static StructureLine corner() {
    return TypeSite.line(
        List.of(START, new Position(20, 64, 0), new Position(20, 64, 20)), List.of(0L, 0L, 0L));
  }

  private static StructureLine stretch(StructureLine whole, int first, int last) {
    return new StructureLine(
        whole.corners(),
        whole.radii(),
        whole.line(),
        whole.stations(),
        first,
        last,
        whole.source());
  }

  private static TypeRequest.Choices drawn(String lining) {
    return new TypeRequest.Choices(
        OptionalLong.empty(),
        Optional.empty(),
        OptionalLong.empty(),
        OptionalLong.empty(),
        OptionalLong.empty(),
        Optional.of(new Name(lining)));
  }

  /// The blocks of the kit's section among the single cells in a part of the site.
  private static List<String> closing(TypeLayout layout, Predicate<Position> in) {
    return layout.cells().stream()
        .filter(cell -> in.test(cell.at()))
        .map(cell -> cell.part().content().block().toString())
        .map(block -> block.replaceAll(".*(turned_[a-z]+_(?:down)?\\d+_\\d+).*", "$1"))
        .distinct()
        .toList();
  }

  private static TypeLayout lay(StructureLine line, TypeDeck deck) {
    return lay(line, StructureType.Kind.BRIDGE, GUIDED, deck, TypeRequest.Choices.none());
  }

  /// Lays a deck of a section that the kit does not have.
  private static TypeLayout layWithout(String section, StructureLine line) {
    var types = TypeText.read("bridge_type t { " + GUIDED + " }");
    var type =
        StructureType.read(TypeSite.problem(types), new Name("t"), StructureType.Kind.BRIDGE);
    return TypeLayout.lay(
        type,
        new TypeRequest(
            line,
            TypeSite.engine(),
            TypeSite.kit(section),
            Ground.level(40),
            TypeSite.ROLES,
            TypeDeck.section(new Name(section))));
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
        .map(block -> block.replaceAll(".*(turned_[a-z]+_(?:down)?\\d+_\\d+).*", "$1"))
        .toList();
  }
}
