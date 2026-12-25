package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static urban_infrastructure.authoring.check.HandBuilt.assertOnly;
import static urban_infrastructure.authoring.check.HandBuilt.assertSound;
import static urban_infrastructure.authoring.check.HandBuilt.at;
import static urban_infrastructure.authoring.check.HandBuilt.failed;

import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The water row where the game would make a source once the plan is applied. The cells are of the
/// abutment at x 0, over stone, with air to the west and east of it.
final class CheckWaterTest {
  private static final BlockState SOURCE = water(0);

  private static BlockState water(int level) {
    return new BlockState("minecraft:water", Map.of("level", Integer.toString(level)));
  }

  private static Part wall(String waterlogged) {
    return Part.of(
        HandBuilt.ABUTMENT.role(),
        HandBuilt.ABUTMENT.tag(),
        new BlockState("minecraft:stone_brick_wall", Map.of("waterlogged", waterlogged)));
  }

  /// The bridge with water on both sides of one cell of the abutment.
  private static HandBuilt between(BlockState west, BlockState east) {
    return HandBuilt.bridge().world(-1, 1, 1, west).world(1, 1, 1, east);
  }

  @Test
  void aCellThatWouldFillMustBeSavedWaterlogged() {
    CheckReport dry = between(SOURCE, SOURCE).set(0, 1, 1, wall("false")).check();

    assertOnly(dry, "water_unchanged", at(0, 1, 1));
    assertSound(between(SOURCE, SOURCE).set(0, 1, 1, wall("true")));
  }

  @Test
  void aCellWithOneSourceBesideItStaysDry() {
    assertSound(between(SOURCE, water(1)).set(0, 1, 1, wall("false")));

    CheckReport wet = between(SOURCE, water(1)).set(0, 1, 1, wall("true")).check();

    assertOnly(wet, "water_unchanged", at(0, 1, 1));
  }

  @Test
  void twoCellsThatHeldNoSourceDoNotVouchForEachOther() {
    // Each has one source beside it, and would have two only if the other were one already.
    CheckReport report =
        HandBuilt.bridge()
            .world(-1, 1, 0, SOURCE)
            .world(-1, 1, 1, SOURCE)
            .set(0, 1, 0, wall("true"))
            .set(0, 1, 1, wall("true"))
            .check();

    assertOnly(report, "water_unchanged", at(0, 1, 0), at(0, 1, 1));
  }

  @Test
  void aCellThatFillsMakesTheNextOneFill() {
    // The end cell has sources to the west and north, and the one beside it only to the west until
    // the end cell fills.
    HandBuilt bridge =
        HandBuilt.bridge().world(-1, 1, 0, SOURCE).world(-1, 1, 1, SOURCE).world(0, 1, -1, SOURCE);

    CheckReport report = bridge.set(0, 1, 0, wall("false")).set(0, 1, 1, wall("false")).check();

    assertOnly(report, "water_unchanged", at(0, 1, 0), at(0, 1, 1));
  }

  @Test
  void aClearedCellThatWouldFillHoldsWaterInThePlan() {
    CheckReport left =
        between(SOURCE, SOURCE)
            .without(0, 1, 1)
            .world(0, 1, 1, "minecraft:dirt")
            .removes(0, 1, 1, "minecraft:dirt")
            .check();

    // The abutment has a gap there, which other rows name as well.
    assertEquals(List.of(at(0, 1, 1)), failed(left).get("water_unchanged"));

    CheckReport filled =
        between(SOURCE, SOURCE).without(0, 1, 1).floods(0, 1, 1, "minecraft:dirt").check();

    assertNull(failed(filled).get("water_unchanged"));
  }

  @Test
  void aSourceBehindAClosedFaceDoesNotCount() {
    var leaves = new BlockState("minecraft:oak_leaves", Map.of("waterlogged", "true"));

    // The leaves are a source that nobody built here, but all their sides are whole.
    assertNull(
        failed(between(leaves, SOURCE).set(0, 1, 1, wall("false")).check()).get("water_unchanged"));
  }

  @Test
  void noSourceFormsOverAnEmptyCell() {
    CheckReport report =
        between(SOURCE, SOURCE).world(0, 0, 1, "minecraft:air").set(0, 1, 1, wall("false")).check();

    // The abutment has lost its ground there, which another row names.
    assertNull(failed(report).get("water_unchanged"));
  }

  @Test
  void aClearedCellThatIsWrittenAsWaterHasToFill() {
    CheckReport report =
        HandBuilt.bridge().without(0, 1, 1).floods(0, 1, 1, "minecraft:dirt").check();

    assertEquals(List.of(at(0, 1, 1)), failed(report).get("water_unchanged"));
  }

  @Test
  void aSourceIsCountedWhereTheTwoFacesBetweenLeaveAQuarterOpen() {
    // North, east, south and west of the cell, in the order of the shapes.
    List<Position> beside = List.of(at(20, 1, -1), at(21, 1, 0), at(20, 1, 1), at(19, 1, 0));
    Position at = at(20, 1, 0);
    for (ShapedSides.Shaped into : ShapedSides.all()) {
      for (ShapedSides.Shaped from : ShapedSides.all()) {
        for (int side = 0; side < 4; side++) {
          Position other = null;
          for (int next = 0; next < 4 && other == null; next++) {
            if (next != side && into.sides().get(next) != 15) {
              other = beside.get(next);
            }
          }
          Position shaped = beside.get(side);
          Part dry = Part.of(HandBuilt.ABUTMENT.role(), HandBuilt.ABUTMENT.tag(), into.dry());

          CheckReport report =
              HandBuilt.bridge()
                  .set(at.x(), at.y(), at.z(), dry)
                  .world(shaped.x(), shaped.y(), shaped.z(), from.wet())
                  .world(other.x(), other.y(), other.z(), SOURCE)
                  .check();

          boolean passes = (into.sides().get(side) | from.sides().get((side + 2) % 4)) != 15;

          assertEquals(
              passes,
              failed(report).getOrDefault("water_unchanged", List.of()).contains(at),
              into.dry() + " from " + from.dry() + " on side " + side);
        }
      }
    }
  }

  /// The end cell of the abutment, which fills between sources to the west and east of it and has
  /// one more side, to the north, that no part of the bridge is on.
  private static HandBuilt corner(Part part) {
    return HandBuilt.bridge().world(-1, 1, 0, SOURCE).world(1, 1, 0, SOURCE).set(0, 1, 0, part);
  }

  @Test
  void aNewSourceMayNotStandBesideWhatWaterRunsInto() {
    for (BlockState there :
        List.of(
            new BlockState("minecraft:air", Map.of()),
            water(2),
            new BlockState("minecraft:torch", Map.of()),
            new BlockState("minecraft:short_grass", Map.of()))) {
      CheckReport report = corner(wall("true")).world(0, 1, -1, there).check();

      assertEquals(List.of(at(0, 1, 0)), failed(report).get("water_unchanged"), there.block());
    }
    for (BlockState there : List.of(SOURCE, new BlockState("minecraft:stone", Map.of()))) {
      CheckReport report = corner(wall("true")).world(0, 1, -1, there).check();

      assertNull(failed(report).get("water_unchanged"), there.block());
    }
  }

  @Test
  void aNewSourceMayStandBesideAirWhereItClosesTheSideToIt() {
    for (ShapedSides.Shaped shaped : ShapedSides.all()) {
      Part part = Part.of(HandBuilt.ABUTMENT.role(), HandBuilt.ABUTMENT.tag(), shaped.wet());

      CheckReport report = corner(part).check();

      // A side that the block closes is no way for a source to come in by.
      if (shaped.sides().get(1) != 15 && shaped.sides().get(3) != 15) {
        assertEquals(
            shaped.sides().get(0) != 15,
            failed(report).getOrDefault("water_unchanged", List.of()).contains(at(0, 1, 0)),
            shaped.dry().toString());
      }
    }
  }

  @Test
  void aNewSourceMayNotStandOverWhatWaterRunsIntoUnlessItClosesItsUnderside() {
    for (ShapedSides.Shaped shaped : ShapedSides.all()) {
      Part part = Part.of(HandBuilt.ABUTMENT.role(), HandBuilt.ABUTMENT.tag(), shaped.wet());

      // A bamboo shoot holds water up as ground does, and water washes it away.
      CheckReport report =
          corner(part)
              .world(0, 1, -1, "minecraft:stone")
              .world(0, 0, 0, "minecraft:bamboo_sapling")
              .check();

      // A side that the block closes is no way for a source to come in by.
      boolean fills = shaped.sides().get(1) != 15 && shaped.sides().get(3) != 15;
      if (fills) {
        assertEquals(
            !shaped.under(),
            failed(report).getOrDefault("water_unchanged", List.of()).contains(at(0, 1, 0)),
            shaped.dry().toString());
      }
    }
  }

  @Test
  void onlyAColumnMayStandWhereWaterWouldForm() {
    Part brace = Part.of(HandBuilt.BEAM.role(), "t400", wall("true").content());

    CheckReport report = between(SOURCE, SOURCE).set(0, 1, 1, brace).check();

    assertOnly(report, "water_unchanged", at(0, 1, 1));
  }
}
