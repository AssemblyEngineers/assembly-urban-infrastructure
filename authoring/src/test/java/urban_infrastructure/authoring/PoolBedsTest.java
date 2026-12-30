package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import earthworks.authoring.NaturalGround;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.BiFunction;
import org.assemblyengine.authoring.api.DesignLink;
import org.assemblyengine.authoring.api.DesignRow;
import org.assemblyengine.authoring.api.DesignValue;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The planned pool of a spillway whose water body is a channel with a rounded corner. The channel
/// runs from z 0 to z 20 along x 0 and turns toward x 20, 3 wide, at level 60 and 2 deep.
final class PoolBedsTest {
  private static final OptionalLong BED = OptionalLong.of(58);

  @Test
  void aRoundedCornerMovesThePoolInward() {
    PoolBeds beds = of(List.of(8L));

    assertEquals(BED, beds.bed(0, 5));
    assertEquals(BED, beds.bed(2, 18));
    assertEquals(OptionalLong.empty(), beds.bed(0, 20));
  }

  @Test
  void aRadiusListOfAnotherLengthRoundsNothing() {
    PoolBeds beds = of(List.of(8L, 8L));

    assertEquals(OptionalLong.empty(), beds.bed(2, 18));
    assertEquals(BED, beds.bed(0, 20));
  }

  /// The ground there is what a bent wall brings a short buried run of its footing up to.
  @Test
  void aDamReadsItsGroundInThePoolAsUnderTheBed() {
    var box = new Box(new Position(-32, 0, -32), new Position(32, 96, 32));
    var standing =
        new WallTerrain(
            SupportTerrain.flat(70),
            state ->
                state.block().equals("minecraft:air")
                    ? NaturalGround.Kind.NONE
                    : NaturalGround.Kind.ROCK,
            box,
            0,
            true,
            false,
            Map.of());
    var dam =
        new TypeSpec.Wall(
            new Name("stone"),
            4,
            Ratio.ZERO,
            Ratio.ZERO,
            List.of(),
            Optional.empty(),
            0,
            Optional.of(new Name("footing")),
            2,
            3,
            0,
            true,
            0,
            OptionalLong.empty(),
            false,
            true,
            Supports.Bearing.ROCK,
            1);

    WallTerrain ground = standing.over(of(List.of(8L)), dam);

    assertEquals(57, ground.surface(0, 5));
    assertEquals(70, ground.surface(10, 5));
  }

  private static PoolBeds of(List<Long> radius) {
    Element weir =
        proxy(
            Element.class,
            (method, arguments) ->
                switch (method) {
                  case "has" -> List.of("dam", "lower").contains(text(arguments[0]));
                  case "element" ->
                      new Name(text(arguments[0]).equals("dam") ? "dyke" : "tail_water");
                  default -> throw new AssertionError(method);
                });
    Map<Name, DesignValue> written =
        Map.of(
            new Name("shape"), new DesignValue.Word(new Name("channel")),
            new Name("points"),
                new DesignValue.Positions(
                    List.of(
                        new Position(0, 60, 0), new Position(0, 60, 20), new Position(20, 60, 20))),
            new Name("width"), new DesignValue.IntegerValue(3),
            new Name("radius"), new DesignValue.Integers(radius),
            new Name("level"), new DesignValue.IntegerValue(60),
            new Name("depth"), new DesignValue.IntegerValue(2));
    Problem problem =
        proxy(
            Problem.class,
            (method, arguments) -> {
              if (!method.equals("outgoing")) {
                throw new AssertionError(method);
              }
              var link = (DesignLink) arguments[0];
              return List.of(
                  new DesignRow(
                      link.component(),
                      link.kind(),
                      new Name("tail_water"),
                      link.reference(),
                      List.of(),
                      false,
                      written));
            });
    return PoolBeds.of(problem, List.of(weir), new Name("dyke"));
  }

  private static String text(Object name) {
    return ((Name) name).text();
  }

  private static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> answer) {
    return type.cast(
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (_, method, arguments) -> answer.apply(method.getName(), arguments)));
  }
}
