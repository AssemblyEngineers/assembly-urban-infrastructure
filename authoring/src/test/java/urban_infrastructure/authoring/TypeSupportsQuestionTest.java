package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedSupport;
import urban_infrastructure.StructureMembers;

/// The question that a caller is given, held to what the solve of the bridge over the same road
/// does.
final class TypeSupportsQuestionTest {
  private static final int LAST = 65;

  /// A road 9 wide, carried by std_piers from station 0 to 65, with a bank directly under the deck
  /// of its first stations.
  private static BridgeSite onABank() {
    var site = new BridgeSite();
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(76, 64, 0)));
    site.road.put("width", 9L);
    site.bridge.put("carries", "road");
    site.bridge.put("from", 0L);
    site.bridge.put("to", (long) LAST);
    site.bridge.put("type", "std_piers");
    site.ground = (x, _) -> x < 20 ? 63 : 40;
    return site;
  }

  private static TypeRequest request(Problem problem) {
    StructureLine whole = Host.read(problem, problem.named(new Name("road"))).line();
    var line =
        new StructureLine(
            whole.corners(),
            whole.radii(),
            whole.line(),
            whole.stations(),
            0,
            LAST,
            whole.source());
    return new TypeRequest(
        line,
        problem::lower,
        problem.element().kitOrDefault(StructureMembers.KIT),
        Ground.level(0),
        TypeSite.ROLES,
        TypeDeck.carried(9, 1));
  }

  private static SupportWorld world(Problem problem, Predicate<Position> owned) {
    return SupportWorld.of(problem.world(), NaturalGround.read(problem), owned, -64);
  }

  private static Supports.Question question(Problem problem, TypeRequest request) {
    StructureType type =
        StructureType.read(problem, new Name("std_piers"), StructureType.Kind.BRIDGE);
    return TypeSupports.of(type, request).question(problem, world(problem, _ -> false), List.of());
  }

  @Test
  void holdsTheStationsAndColumnsAtWhichTheDeckLiesOnTheGround() {
    Problem problem = onABank().problem();

    Supports.Question question = question(problem, request(problem));

    assertEquals(
        Set.copyOf(IntStream.range(0, 20).boxed().toList()), Set.copyOf(question.grounded()));
    assertEquals(20 * 9, question.resting().size());
    assertTrue(question.resting().contains(new Position(19, 0, -4)));
    assertFalse(question.resting().contains(new Position(20, 0, 0)));
  }

  /// The ground takes the support wanted on the bank, which the bridge leaves out. Without the two
  /// sets the same question is refused.
  @Test
  void placesTheSupportsThatTheBridgeOverTheSameRoadPlaces() {
    BridgeSite site = onABank();
    Problem problem = site.problem();
    Supports.Question question = question(problem, request(problem));

    var placed = assertInstanceOf(Supports.Answer.Placed.class, Supports.place(question));
    List<SolvedSupport> solved = site.accept(site.solved()).line().supports();

    var standing = placed.places().stream().filter(place -> !place.leftOut()).toList();
    assertTrue(standing.size() < placed.places().size(), "the ground takes one");
    var spans =
        solved.stream()
            .filter(support -> support.outcome() != SolvedSupport.SKIPPED)
            .map(support -> List.of(support.firstStation(), support.lastStation()))
            .distinct()
            .toList();
    assertEquals(standing.size(), spans.size());
    for (Supports.Place place : standing) {
      assertTrue(
          spans.stream()
              .anyMatch(span -> place.station() >= span.get(0) && place.station() <= span.get(1)),
          "station " + place.station() + " of " + spans);
    }

    var bare =
        new Supports.Question(
            question.walk(),
            question.first(),
            question.last(),
            question.rows(),
            question.deck(),
            question.maxSpan(),
            question.span(),
            question.startAbutment(),
            question.endAbutment(),
            question.lowest(),
            question.highest(),
            question.clearOverRoad(),
            question.clearOverWater(),
            question.inWater(),
            question.below(),
            question.keepOut(),
            question.world());
    assertInstanceOf(Supports.Answer.Refused.class, Supports.place(bare));
  }

  @Test
  void takesNoCellForGroundThatTheSiteBuilt() {
    Problem problem = onABank().problem();
    StructureType type =
        StructureType.read(problem, new Name("std_piers"), StructureType.Kind.BRIDGE);

    Supports.Question question =
        TypeSupports.of(type, request(problem))
            .question(problem, world(problem, at -> at.y() == 63), List.of());

    assertEquals(Set.of(), Set.copyOf(question.grounded()));
    assertEquals(Set.of(), Set.copyOf(question.resting()));
  }

  @Test
  void takesTheClearHeightsOfTheSiteAndWhatIsBelow() {
    BridgeSite site = onABank();
    Problem problem = site.problem();
    StructureType type =
        StructureType.read(problem, new Name("std_piers"), StructureType.Kind.BRIDGE);
    TypeSupports asked = TypeSupports.of(type, request(problem));
    var below =
        List.of(
            new Supports.Below(
                new Name("lane"), Supports.Below.Kind.ROADWAY, List.of(new Position(30, 41, 0))));

    Supports.Question unset = asked.question(problem, world(problem, _ -> false), below);
    site.settings.put("clear_over_road", 9L);
    site.settings.put("clear_over_water", 11L);
    Supports.Question set = asked.question(problem, world(problem, _ -> false), below);

    assertEquals(List.of(4L, 6L), List.of(unset.clearOverRoad(), unset.clearOverWater()));
    assertEquals(List.of(9L, 11L), List.of(set.clearOverRoad(), set.clearOverWater()));
    assertEquals(below, set.below());
    assertFalse(set.inWater());

    site.settings.put("clear_over_road", 65L);
    assertThrows(Refusal.class, () -> asked.question(problem, world(problem, _ -> false), below));
  }

  @Test
  void keepsOffTheBoxesOfTheRequestOrElseThoseOfTheSolvesTarget() {
    BridgeSite site = onABank();
    var box = TestStructure.box(20, 40, -2, 22, 50, 2);
    site.bridge.put("keep", List.of(box));
    Problem problem = site.problem();
    var given = new KeepOut(new Name("arch"), List.of(), List.of());

    Supports.Question read = question(problem, request(problem));
    Supports.Question kept = question(problem, request(problem).keeping(given));

    assertEquals(List.of(box), read.keepOut().keep());
    assertEquals(given, kept.keepOut());
  }
}
