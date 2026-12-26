package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.authoring.check.CheckReport;

/// The shared solve, with a kind that gives it only what a kind of another component can, and a
/// bridge's line and layout for its own.
final class StructureSolverTest {
  private static final Box DECK_CELLS = new Box(new Position(20, 64, -1), new Position(20, 65, 1));

  /// A kind called `thing`, which answers what a bridge does and leaves every other method alone.
  private static class Thing extends StructureDesign {
    final BridgeStructure bridge;

    /// The rows that the check ran.
    final List<String> ran = new ArrayList<>();

    Thing(BridgeStructure bridge) {
      this.bridge = bridge;
    }

    @Override
    protected String word() {
      return "thing";
    }

    @Override
    protected SolvedInputs inputs() {
      return bridge.inputs();
    }

    @Override
    protected StructureLine line() {
      return bridge.line();
    }

    @Override
    protected KeepOut keepOut() {
      return bridge.keepOut();
    }

    @Override
    protected Box declared() {
      return bridge.declared();
    }

    @Override
    protected TypeLayout lay() {
      return bridge.lay();
    }

    @Override
    protected String summary(TypeLayout layout, List<Position> felled) {
      return "Done.";
    }

    @Override
    protected String checked(CheckReport report) {
      ran.addAll(report.ran());
      return "";
    }
  }

  private static Outcome solve(BridgeSite site, UnaryOperator<Thing> kind) {
    return new StructureSolver(
            (problem, before) -> kind.apply(new Thing(BridgeStructure.read(problem, before))))
        .solve(site.problem(), null);
  }

  private static Stopped stopped(BridgeSite site, UnaryOperator<Thing> kind) {
    Outcome outcome = solve(site, kind);
    assertTrue(outcome instanceof Stopped, outcome.toString());
    return (Stopped) outcome;
  }

  private static Solution solved(BridgeSite site, UnaryOperator<Thing> kind) {
    Outcome outcome = solve(site, kind);
    if (outcome instanceof Stopped stopped) {
      throw new AssertionError(stopped.summary());
    }
    return (Solution) outcome;
  }

  private static Refusal refusal(String said) {
    return new Refusal(said, DECK_CELLS);
  }

  /// A kind that refuses at each of the places it may, where `said` names the place.
  private static Thing refusing(Thing plain, Set<String> places) {
    return new Thing(plain.bridge) {
      @Override
      void requireLaid(TypeLayout layout, Lowered lowered) {
        if (places.contains("laid")) {
          throw refusal("laid");
        }
      }

      @Override
      protected void require(TypeLayout layout, Lowered lowered) {
        if (places.contains("require")) {
          throw refusal("require");
        }
      }

      @Override
      void requireWater(Lowered lowered, Set<Position> filled) {
        if (places.contains("water")) {
          throw refusal("water");
        }
      }
    };
  }

  /// The wide water of the water tests with a source that a footing makes and that could pour out.
  private static BridgeSite pouring() {
    Position foot = BridgeWaterTest.foot(BridgeWaterTest.wideWater());
    return BridgeWaterTest.filledFoot(foot, new BlockState("minecraft:air", Map.of()));
  }

  @Test
  void asksForItsRefusalsInOrder() {
    BridgeSite kept = pouring();
    kept.bridge.put("keep", List.of(DECK_CELLS));
    String keep = "The structure arch would touch keep box 1, from [20, 64, -1] to [20, 65, 1].";

    assertEquals(
        "laid", stopped(kept, it -> refusing(it, Set.of("laid", "require", "water"))).summary());
    assertEquals(keep, stopped(kept, it -> refusing(it, Set.of("require", "water"))).summary());
    assertEquals(
        "require", stopped(pouring(), it -> refusing(it, Set.of("require", "water"))).summary());
    assertEquals("water", stopped(pouring(), it -> refusing(it, Set.of("water"))).summary());

    // Then the water that would pour out, in words that fit a kind without supports.
    String spill = stopped(pouring(), it -> it).summary();
    assertTrue(spill.startsWith("The thing arch would make a water source at ["), spill);
    assertTrue(spill.endsWith("]. Move the thing, or use a kit of full blocks."), spill);
  }

  @Test
  void runsTheRowsOfEveryStructureForAKindThatNamesNone() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    var things = new ArrayList<Thing>();

    Solution solution =
        solved(
            site,
            it -> {
              things.add(it);
              return it;
            });

    assertEquals(
        List.of(
            "supports_keep_their_size",
            "clearance_below",
            "cells_allowed",
            "inside_declared_box",
            "removals_allowed",
            "water_unchanged"),
        things.getFirst().ran);
    assertEquals(1, site.accept(solution).revision());
  }

  @Test
  void saysWhyTheEngineCannotLowerTheLayout() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    // Only the whole layout has this many cells: what walks the line for the supports has fewer.
    site.relaid =
        lowering ->
            lowering instanceof Lowered lowered && lowered.cells().size() > 200
                ? new LoweringRefused(List.of("first_cause", "second_cause"))
                : lowering;

    Stopped stopped = stopped(site, it -> it);

    assertEquals("The thing arch cannot be planned: first_cause, second_cause.", stopped.summary());
    Stop stop = stopped.stops().getFirst();
    assertEquals("path", stop.subject().orElseThrow().member().text());
    assertEquals("arch", stop.subject().orElseThrow().element().text());
  }

  /// A kind whose claim comes on what the writer refuses, which stands for a layout of its own that
  /// the writer refuses.
  private static Stopped unwritable(BridgeSite site, Runnable writing) {
    return stopped(
        site,
        it ->
            new Thing(it.bridge) {
              @Override
              protected void claim(
                  StructureFormation formation, TypeLayout layout, Lowered lowered) {
                writing.run();
              }
            });
  }

  @Test
  void stopsWhereTheSolutionCannotBeWritten() {
    List<Position> jog =
        List.of(
            new Position(0, 70, 0),
            new Position(100, 70, 0),
            new Position(100, 70, -100),
            new Position(300, 70, -100),
            new Position(300, 70, -94),
            new Position(200, 70, -94));

    Runnable tooLarge = () -> SolvedFormatTest.writeParts(65_537);
    Stopped large = unwritable(BridgeSite.straight("std_piers", 40).valley(40), tooLarge);
    Stopped unlayable =
        unwritable(
            BridgeSite.straight("std_piers", 40).valley(40),
            () ->
                SolvedWriter.write(
                    1,
                    SolvedExample.inputs(),
                    null,
                    SolvedFormatTest.beamed(jog, 0, 10, 50, 7),
                    List.of(),
                    List.of()));

    assertTrue(large.summary().startsWith("The solution takes 65537 parts"), large.summary());
    assertTrue(unlayable.summary().contains("cannot be laid past its bend"), unlayable.summary());
    for (Stopped stopped : List.of(large, unlayable)) {
      assertEquals("path", stopped.stops().getFirst().subject().orElseThrow().member().text());
    }
    // An element that carries another has its line from that one.
    Stop carried = unwritable(carrying(), tooLarge).stops().getFirst();
    assertEquals("carries", carried.subject().orElseThrow().member().text());
  }

  private static void assertGivesNull(String method, UnaryOperator<Thing> kind) {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    var thrown = assertThrows(NullPointerException.class, () -> solve(site, kind));
    assertEquals(method + " gave null", thrown.getMessage());
  }

  @Test
  void namesTheMethodThatGaveNull() {
    assertGivesNull("the function that reads the design", _ -> null);
    assertGivesNull(
        "StructureDesign.word()",
        it ->
            new Thing(it.bridge) {
              @Override
              protected String word() {
                return null;
              }
            });
    assertGivesNull(
        "StructureDesign.line()",
        it ->
            new Thing(it.bridge) {
              @Override
              protected StructureLine line() {
                return null;
              }
            });
    assertGivesNull(
        "StructureDesign.lay()",
        it ->
            new Thing(it.bridge) {
              @Override
              protected TypeLayout lay() {
                return null;
              }
            });
    assertGivesNull(
        "StructureDesign.keepOut()",
        it ->
            new Thing(it.bridge) {
              @Override
              protected KeepOut keepOut() {
                return null;
              }
            });
    assertGivesNull(
        "StructureDesign.declared()",
        it ->
            new Thing(it.bridge) {
              @Override
              protected Box declared() {
                return null;
              }
            });
    assertGivesNull(
        "StructureDesign.inputs()",
        it ->
            new Thing(it.bridge) {
              @Override
              protected SolvedInputs inputs() {
                return null;
              }
            });
    assertGivesNull(
        "StructureDesign.summary()",
        it ->
            new Thing(it.bridge) {
              @Override
              protected String summary(TypeLayout layout, List<Position> felled) {
                return null;
              }
            });
    assertGivesNull(
        "StructureDesign.checked()",
        it ->
            new Thing(it.bridge) {
              @Override
              protected String checked(CheckReport report) {
                return null;
              }
            });
  }

  @Test
  void writesWhatAKindAsksOfAnEarthwork() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);

    Solution solution =
        solved(
            site,
            it ->
                new Thing(it.bridge) {
                  @Override
                  protected void claim(
                      StructureFormation formation, TypeLayout layout, Lowered lowered) {
                    formation
                        .column(70, 40, 20, 3)
                        .face(71, 40, 20, Formation.Side.WEST)
                        .opening(70, 40, 10, 12);
                  }
                });

    Formation.Decoded written = Formation.decode(solution.others().getFirst().data());
    assertTrue(written.rows().contains(new Formation.Row(70, 40, 20, 3, 0)), written.toString());
    assertTrue(
        written.rows().stream().anyMatch(row -> row.x() == 71 && row.faceMask() != 0),
        written.toString());
    assertTrue(
        written.openings().contains(new Formation.Opening(70, 40, 10, 12)), written.toString());
  }

  /// A road at the height of the deck along a whole line, and a bridge that carries it.
  private static BridgeSite carrying() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 3L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    return site;
  }

  @Test
  void leavesTheDeckThatAKindCarriesToItsHost() {
    BridgeSite own = BridgeSite.straight("std_piers", 40).valley(40);
    BridgeSite site = carrying();

    // It lays a deck of its own where the road's is, which no method of its own says to leave.
    Stopped stopped =
        stopped(
            site,
            it ->
                new Thing(it.bridge) {
                  @Override
                  protected TypeLayout lay() {
                    return BridgeStructure.read(own.problem(), own.problem().world()).lay();
                  }
                });

    assertTrue(
        stopped.summary().startsWith("The finished cells of arch fail the check cells_allowed."),
        stopped.summary());
    assertTrue(stopped.summary().contains("[0, 64, -1]"), stopped.summary());
  }

  @Test
  void stopsWithTheReasonWhereTheCarriedDeckCannotBeWorkedOut() {
    BridgeSite own = BridgeSite.straight("std_piers", 40).valley(40);
    BridgeSite site = carrying();
    site.road.remove("width");

    // Its line is not read from its host, so only the shared solve reads the host.
    Outcome outcome =
        new StructureSolver(
                (_, _) -> new Thing(BridgeStructure.read(own.problem(), own.problem().world())))
            .solve(site.problem(), null);

    Stopped stopped = (Stopped) outcome;
    assertEquals("The element road has no width.", stopped.summary());
    assertEquals(
        Optional.of("carries"),
        stopped.stops().getFirst().subject().map(subject -> subject.member().text()));
  }
}
