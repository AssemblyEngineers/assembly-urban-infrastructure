package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.TestStructure.ARCH;
import static urban_infrastructure.authoring.TestStructure.assertStop;
import static urban_infrastructure.authoring.TestStructure.box;
import static urban_infrastructure.authoring.TestStructure.subject;

import earthworks.authoring.Refusal;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

final class KeepOutTest {
  private static final Box GARDEN = box(0, 60, 0, 4, 64, 4);
  private static final Box SHED = box(3, 60, 3, 9, 70, 9);

  @Test
  void stopsForTheFirstKeepBoxInWrittenOrderAndNamesItsEntry() {
    var keepOut = read(Map.of("keep", List.of(SHED, GARDEN)), List.of(GARDEN));

    Refusal refused = keepOut.met(box(3, 62, 3, 3, 62, 3)).orElseThrow();

    assertStop(
        refused,
        "The structure arch would touch keep box 1, from [3, 60, 3] to [9, 70, 9].",
        SHED,
        Optional.of(subject("keep", 0)));
  }

  @Test
  void namesALaterKeepBoxWhenTheEarlierOnesAreClear() {
    var keepOut = read(Map.of("keep", List.of(GARDEN, SHED)), List.of());

    Refusal refused = keepOut.met(box(9, 70, 9, 9, 70, 9)).orElseThrow();

    assertStop(
        refused,
        "The structure arch would touch keep box 2, from [3, 60, 3] to [9, 70, 9].",
        SHED,
        Optional.of(subject("keep", 1)));
  }

  @Test
  void saysThatTheSiteProtectsAProtectedBoxAndNamesNoMember() {
    var keepOut = read(Map.of(), List.of(GARDEN));

    Refusal refused = keepOut.met(box(1, 61, 1, 2, 62, 2)).orElseThrow();

    assertStop(
        refused,
        "The assembly protects the box from [0, 60, 0] to [4, 64, 4], which the "
            + "structure arch would"
            + " touch. If arch belongs there, it can be listed in the allows of that protection.",
        GARDEN,
        Optional.empty());
  }

  @Test
  void countsASharedCellAndNothingBesideTheBox() {
    var keepOut = read(Map.of("keep", List.of(SHED)), List.of());

    for (Box touching :
        List.of(
            box(0, 65, 5, 3, 65, 5),
            box(9, 65, 5, 12, 65, 5),
            box(5, 50, 5, 5, 60, 5),
            box(5, 70, 5, 5, 80, 5),
            box(5, 65, 0, 5, 65, 3),
            box(5, 65, 9, 5, 65, 12))) {
      assertTrue(keepOut.met(touching).isPresent(), touching.toString());
    }
    for (Box beside :
        List.of(
            box(0, 65, 5, 2, 65, 5),
            box(10, 65, 5, 12, 65, 5),
            box(5, 50, 5, 5, 59, 5),
            box(5, 71, 5, 5, 80, 5),
            box(5, 65, 0, 5, 65, 2),
            box(5, 65, 10, 5, 65, 12))) {
      assertEquals(Optional.empty(), keepOut.met(beside), beside.toString());
    }
  }

  @Test
  void stopsForTheFirstBoxThatAnyOfTheCellsMeetsAndNotForTheBoxOfTheFirstCell() {
    var keepOut = read(Map.of("keep", List.of(SHED, GARDEN)), List.of());

    // The first cell meets only the second box, and the second cell only the first.
    Refusal refused =
        keepOut.met(List.of(new Position(0, 60, 0), new Position(9, 70, 9))).orElseThrow();

    assertStop(
        refused,
        "The structure arch would touch keep box 1, from [3, 60, 3] to [9, 70, 9].",
        SHED,
        Optional.of(subject("keep", 0)));
  }

  @Test
  void findsNoStopForCellsThatMissEveryBox() {
    var keepOut = read(Map.of("keep", List.of(SHED)), List.of(GARDEN));

    Optional<Refusal> met = keepOut.met(List.of(new Position(10, 65, 5), new Position(5, 59, 5)));

    assertEquals(Optional.empty(), met);
  }

  /// The Engine refuses the question of a member that the element's kind does not declare.
  @Test
  void readsAKindThatDeclaresNoKeepAsOneWithNoBoxesOfItsOwn() {
    Element road =
        (Element)
            Proxy.newProxyInstance(
                Element.class.getClassLoader(),
                new Class<?>[] {Element.class},
                (_, method, arguments) -> {
                  if (method.getName().equals("name")) {
                    return ARCH;
                  }
                  throw new IllegalArgumentException("the kind of road declares no keep");
                });
    Problem problem =
        (Problem)
            Proxy.newProxyInstance(
                Problem.class.getClassLoader(),
                new Class<?>[] {Problem.class},
                (_, method, _) -> method.getName().equals("element") ? road : List.of(GARDEN));

    KeepOut keepOut = KeepOut.read(problem);

    assertEquals(List.of(), keepOut.keep());
    assertEquals(List.of(GARDEN), keepOut.protections());
  }

  private static KeepOut read(Map<String, Object> members, List<Box> protections) {
    return KeepOut.read(TestStructure.problem(members, Map.of(), protections));
  }
}
