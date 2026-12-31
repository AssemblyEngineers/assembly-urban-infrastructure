package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.LongBinaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.SolvedMember;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import urban_infrastructure.Solved;

final class BridgeFormationTest {
  /// The rows of a solution's formation, by x.
  private static Map<Integer, List<Formation.Row>> rows(Solution solution) {
    SolvedMember member = solution.others().getFirst();
    assertEquals("formation", member.member().text());
    return rows(member.data());
  }

  private static Map<Integer, List<Formation.Row>> rows(ByteBuffer data) {
    var rows = new TreeMap<Integer, List<Formation.Row>>();
    for (Formation.Row row : Formation.decode(data).rows()) {
      rows.computeIfAbsent(row.x(), _ -> new ArrayList<>()).add(row);
    }
    return rows;
  }

  private static List<String> heights(List<Formation.Row> rows) {
    return rows.stream()
        .map(row -> row.z() + " at " + row.topY() + " clear " + row.clearAbove())
        .toList();
  }

  @Test
  void asksForTheAbutmentsAndTheGroundOfEachSupportAndNothingUnderASpan() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 0 || x >= 40 ? 70 : 40;

    var rows = rows(site.solved());

    assertEquals(
        List.of("-1 at 63 clear 9", "0 at 63 clear 9", "1 at 63 clear 9"), heights(rows.get(0)));
    assertEquals(heights(rows.get(0)), heights(rows.get(40)));
    assertEquals(
        "[0, 7, 8, 9, 10, 15, 16, 17, 18, 22, 23, 24, 25, 30, 31, 32, 33, 40]",
        rows.keySet().toString());
    // Over a footing the air is kept up to the soffit, which is at 64.
    assertEquals(
        List.of("-1 at 40 clear 23", "0 at 40 clear 23", "1 at 40 clear 23", "2 at 40 clear 23"),
        heights(rows.get(10)));
  }

  /// Piers along 40 blocks whose deck has three layers of an underside below it.
  private static BridgeSite linedPiers() {
    return lined("std_piers", 40, 3);
  }

  private static BridgeSite lined(String type, long length, long deep) {
    BridgeSite site = BridgeSite.straight(type, length);
    site.types =
        TypeSources.library()
            .replaceFirst(
                "(?m)^bridge_type " + type + " \\{",
                "$0\n  underside = belly\n  underside_deep = " + deep);
    return site;
  }

  @Test
  void keepsTheAirUpToTheSoffitThatAnUndersideLowers() {
    BridgeSite site = linedPiers();
    site.ground = (x, _) -> x <= 0 || x >= 40 ? 70 : 40;
    // Banks of soil, so that no rock stands in the place of the underside.
    for (long x : new long[] {0, 40}) {
      for (long z = -1; z <= 1; z++) {
        for (long y = 58; y <= 70; y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:dirt");
        }
      }
    }

    var rows = rows(site.solved());

    assertEquals(
        List.of("-1 at 60 clear 12", "0 at 60 clear 12", "1 at 60 clear 12"), heights(rows.get(0)));
    assertEquals(
        List.of("-1 at 40 clear 20", "0 at 40 clear 20", "1 at 40 clear 20", "2 at 40 clear 20"),
        heights(rows.get(10)));
  }

  /// Rock in the place of an underside is all that closes the deck there, so an earthwork that dug
  /// it out would leave the next solve with blocks to set.
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void holdsTheRockThatTakesThePlaceOfAnUnderside(boolean carried) {
    BridgeSite site = linedPiers();
    if (carried) {
      site.bridge.remove("path");
      site.bridge.remove("width");
      site.bridge.put("carries", "road");
      site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
      site.road.put("width", 3L);
    }
    // Rock in the rows of the underside at both ends and under a span, and a hill over the deck
    // under another.
    LongBinaryOperator ground =
        (x, _) -> x <= 3 || x >= 37 || x >= 19 && x <= 21 ? 62 : x == 12 || x == 13 ? 70 : 40;
    site.ground = ground;

    Solution first = site.solved();
    var rows = rows(first);
    site.build(site.accept(first));
    // The earthwork digs or fills each column that it has a row for to the height of that row.
    var held = new HashMap<Position, Long>();
    rows.values()
        .forEach(column ->
            column.forEach(row -> held.put(new Position(row.x(), 0, row.z()), (long) row.topY())));
    site.ground = (x, z) -> held.getOrDefault(new Position(x, 0, z), ground.applyAsLong(x, z));
    List<String> built = blocks(site);
    site.build(site.accept(site.solved()));

    assertEquals(built, blocks(site));
    assertEquals(
        List.of("-1 at 62 clear 10", "0 at 62 clear 10", "1 at 62 clear 10"), heights(rows.get(0)));
    assertEquals(heights(rows.get(0)), heights(rows.get(40)));
    assertTrue(heights(rows.get(20)).containsAll(held(62, 0, -1, 0, 1)), rows.get(20).toString());
    assertNull(rows.get(12));
  }

  /// On a slanted line, another station sets blocks of the bridge down through columns where rock
  /// took the place of the underside. Earthworks fits no surface with a dip two blocks below all
  /// around it, so the rows there stay at the rock.
  @ParameterizedTest
  @CsvSource({"std_arch, 5, 2", "std_arch, 5, 3", "std_piers, 7, 2", "std_piers, 7, 3"})
  void holdsTheRockUnderASlantedDeckWithoutAPit(String type, long width, long deep) {
    BridgeSite site = lined(type, 24, deep);
    // The stand-in lays braces only on a line along an axis, so the arch here is its ribs.
    site.types =
        site.types.replaceFirst(
            "(?ms)(^bridge_type std_arch \\{.*?)^  braces = \\[.*?^  \\]\\R", "$1");
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(24, 64, 8)));
    site.bridge.put("width", width);
    // A gorge between two banks, with one block of soil over the rock.
    site.ground = (x, _) -> x < 7 || x > 17 ? 63 : 51;
    for (long x = -8; x <= 32; x++) {
      for (long z = -8; z <= 16; z++) {
        site.blocks.put(new Position(x, site.ground.applyAsLong(x, z), z), "minecraft:dirt");
      }
    }

    var tops = new TreeMap<String, Long>();
    var at = new HashMap<Position, Long>();
    rows(site.solved())
        .values()
        .forEach(column ->
            column.forEach(row -> at.put(new Position(row.x(), 0, row.z()), (long) row.topY())));
    at.forEach((column, top) -> {
      long lowest =
          Stream.of(new long[] {-1, 0}, new long[] {1, 0}, new long[] {0, -1}, new long[] {0, 1})
              .map(side -> new Position(column.x() + side[0], 0, column.z() + side[1]))
              .filter(at::containsKey)
              .mapToLong(at::get)
              .min()
              .orElse(Long.MIN_VALUE);
      if (lowest >= top + 2) {
        tops.put(column.x() + "," + column.z(), top);
      }
    });
    assertEquals(Map.of(), tops, "pits");
    var under = new TreeMap<String, Long>();
    at.forEach((column, top) -> {
      if ((column.x() < 7 || column.x() > 17) && top < 62) {
        under.put(column.x() + "," + column.z(), top);
      }
    });
    assertEquals(Map.of(), under, "rows on a bank under the rock");
    // Under the middle of the deck the rock at 62 closes it on both banks.
    assertEquals(62L, at.get(new Position(2, 0, 1)));
    assertEquals(62L, at.get(new Position(22, 0, 7)));
  }

  /// With one layer of an underside, the block over the soffit is the carried deck.
  @Test
  void asksNothingOfAColumnUnderACarriedDeckThatAHillStandsOver() {
    BridgeSite site = linedPiers();
    site.types = site.types.replace("underside_deep = 3", "underside_deep = 1");
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 3L);
    site.ground = (x, _) -> x >= 16 && x <= 24 ? 70 : 40;
    // The road claims its deck, so the bridge sees no ground where its blocks are.
    var claimed = Formation.builder();
    for (int x = 0; x <= 40; x++) {
      for (int z = -1; z <= 1; z++) {
        claimed.hold(x, z, 64, 64, new BlockState("minecraft:air", Map.of()));
      }
    }
    site.roadFiles.put("formation", file(claimed));

    var rows = rows(site.solved());

    assertNull(rows.get(20), String.valueOf(rows.get(20)));
  }

  private static ByteBuffer file(Formation.Builder formation) {
    var file = new ByteArrayOutputStream();
    assertDoesNotThrow(() -> formation.writeTo(file));
    return ByteBuffer.wrap(file.toByteArray());
  }

  /// The rows that [BridgeFormation#claim] asks for of the abutments of a bridge and of the columns
  /// that are left to rock, by x.
  private static Map<Integer, List<Formation.Row>> claimed(
      BridgeSite site, Map<Position, Long> leftToRock) {
    BridgeDesign design = site.design();
    var formation = Formation.builder();
    BridgeFormation.claim(
        design,
        new Lowered(Map.of(), Map.of()),
        List.of(),
        Set.of(),
        leftToRock,
        new StructureFormation(formation, StructureRecord.open(design.problem())));
    return rows(file(formation));
  }

  /// The abutments hold their columns at 60, under the soffit at 61. Rock over that takes a row and
  /// the face that is drawn on it up to its own top, and rock under it moves neither.
  @Test
  void raisesAnAbutmentToTheRockAndNeverLowersIt() {
    BridgeSite site = linedPiers();
    Map<Position, Long> rock =
        Map.of(
            new Position(0, 0, 0), 62L,
            new Position(40, 0, 0), 55L,
            new Position(20, 0, 0), 55L);

    var rows = claimed(site, rock);

    assertEquals(
        List.of("-1 at 60 clear 12", "0 at 62 clear 10", "1 at 60 clear 12"), heights(rows.get(0)));
    assertEquals(
        List.of("-1 at 60 clear 12", "0 at 60 clear 12", "1 at 60 clear 12"),
        heights(rows.get(40)));
    // A column under a span gets a row of its own, with the air over it clear up to the soffit.
    assertEquals(List.of("0 at 55 clear 5"), heights(rows.get(20)));
    assertEquals(
        List.of("0,-1 at 60", "0,0 at 62", "0,1 at 60", "40,-1 at 60", "40,0 at 60", "40,1 at 60"),
        BridgeFormation.faces(site.design(), rock).stream()
            .map(face -> face.x() + "," + face.z() + " at " + face.top())
            .toList());
  }

  /// The carried element holds its columns at the height of its own deck.
  @Test
  void leavesAColumnThatTheCarriedDeckHoldsToIt() {
    BridgeSite site = linedPiers();
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 3L);
    var carried = Formation.builder();
    for (int x = 0; x <= 40; x++) {
      for (int z = -1; z <= 1; z++) {
        carried.column(x, z, 64, 0);
      }
    }
    site.roadFiles.put("formation", file(carried));

    var rows = claimed(site, Map.of(new Position(20, 0, 0), 55L, new Position(20, 0, 2), 55L));

    assertEquals(List.of(2), rows.get(20).stream().map(Formation.Row::z).toList());
  }

  /// Under a deck, the carried element holds the block that an underside takes. An earthwork takes
  /// one height in a column, so there the end of a bridge with an underside takes the element's. An
  /// end without an underside keeps its own, whatever the element states.
  @ParameterizedTest
  @CsvSource({
    "true, 63, '-1 at 63 clear 9, 0 at 63 clear 9, 1 at 60 clear 12'",
    "true, 62, '-1 at 62 clear 10, 0 at 62 clear 10, 1 at 60 clear 12'",
    "false, 62, '-1 at 63 clear 9, 0 at 63 clear 9, 1 at 63 clear 9'"
  })
  void holdsAnEndAtTheHeightThatTheCarriedElementHoldsThere(
      boolean lined, int stated, String ends) {
    BridgeSite site = lined ? linedPiers() : BridgeSite.straight("std_piers", 40);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 3L);
    // The element leaves one column of each end to the bridge.
    var carried = Formation.builder();
    for (int x : new int[] {0, 40}) {
      for (int z = -1; z <= 0; z++) {
        carried.column(x, z, stated, 0);
      }
    }
    site.roadFiles.put("formation", file(carried));

    var rows = claimed(site, Map.of());

    assertEquals(ends, String.join(", ", heights(rows.get(0))));
    assertEquals(ends, String.join(", ", heights(rows.get(40))));
    // The faces of an end are drawn at the heights that it holds.
    assertEquals(
        rows.get(0).stream().map(row -> (long) row.topY()).toList(),
        BridgeFormation.faces(site.design(), Map.of()).stream()
            .filter(face -> face.x() == 0)
            .map(face -> (long) face.top())
            .toList());
  }

  /// Across a slanted line, one column lies in the stretches of two stations, and one of them finds
  /// lower rock further along. The column keeps the higher, which is its own.
  @Test
  void keepsTheHigherRockOfTwoStationsInOneColumn() {
    BridgeSite site = lined("std_piers", 24, 3);
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(24, 64, 12)));
    site.ground = (x, _) -> x < 12 ? 63 : 61;

    var rows = rows(site.solved());

    assertTrue(heights(rows.get(11)).contains("6 at 63 clear 0"), heights(rows.get(11)).toString());
  }

  /// The blocks of every cell around the deck of 40 blocks, as the world now is.
  private static List<String> blocks(BridgeSite site) {
    var blocks = new ArrayList<String>();
    for (long x = -2; x <= 42; x++) {
      for (long z = -4; z <= 4; z++) {
        for (long y = 55; y <= 68; y++) {
          blocks.add(x + "," + y + "," + z + " " + site.block(x, y, z));
        }
      }
    }
    return blocks;
  }

  /// A valley with the spur of a hill, which rises 1 in 2 toward the low z and stands `over` blocks
  /// over the deck beside its left edge, from x 40 to 50.
  private static BridgeSite besideASpur(long over) {
    BridgeSite site = BridgeSite.straight("std_bents", 91);
    site.bridge.put("width", 5L);
    site.ground =
        (x, z) -> {
          long base = x <= 1 || x >= 90 ? 63 : Math.max(54, 63 - Math.min(x - 1, 90 - x));
          long spur =
              Math.round(64 + over + 0.5 * (-3 - z) - Math.max(0, Math.abs(x - 45) - 5) * 0.5);
          return Math.min(90, Math.max(base, spur));
        };
    // Soil over rock.
    for (long x = -3; x <= 94; x++) {
      for (long z = -12; z <= 6; z++) {
        for (long y = 50; y <= site.ground.applyAsLong(x, z); y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:dirt");
        }
      }
    }
    return site;
  }

  @Test
  void holdsTheTopOfAHillThatStandsOverTheSoffitBesideTheDeck() {
    var rows = rows(besideASpur(5).solved()).get(45);

    // The column beside the deck, at z -3, is held where the hill stands. The deck's left edge at
    // z -2 has the hill over its soffit too, and is asked nothing of.
    assertEquals("-3 at 69 clear 0", heights(rows).getFirst());
    assertEquals(List.of(), rows.stream().filter(row -> row.z() == -2).toList());
  }

  @Test
  void asksNothingOfAColumnWhoseHillReachesTheTopOfTheDeclaredBox() {
    var rows = rows(besideASpur(9).solved()).get(45);

    assertEquals(List.of(), rows.stream().filter(row -> row.z() <= -2).toList());
  }

  @Test
  void givesAnAbutmentsColumnTheHeightOfTheDeckThereOnAClimbOnASlant() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 72, 40)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", 5L);
    site.bridge.put("to", 28L);

    var rows = rows(site.solved()).get(1);

    // The deck of this column is at 64, at the station before the first of the stretch.
    assertEquals(List.of("3 at 63 clear 9", "4 at 64 clear 9"), heights(rows));
  }

  @Test
  void facesEachAbutmentTowardTheSpanAndNothingElse() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 0 || x >= 40 ? 70 : 40;

    var faced =
        Formation.decode(site.solved().others().getFirst().data()).rows().stream()
            .filter(row -> row.faceMask() != 0)
            .map(row -> row.x() + "," + row.z() + " " + row.faceMask())
            .toList();

    // East is 2 and west is 1.
    assertEquals(List.of("0,-1 2", "0,0 2", "0,1 2", "40,-1 1", "40,0 1", "40,1 1"), faced);
  }

  @Test
  void facesEveryColumnThatASlantedAbutmentTurnsTowardTheSpan() {
    BridgeSite site = BridgeSite.straight("std_beam", 14);
    site.ground = (x, z) -> x + z <= 0 || x + z >= 20 ? 70 : 40;
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(10, 64, 10)));

    var faced =
        Formation.decode(site.solved().others().getFirst().data()).rows().stream()
            .filter(row -> row.faceMask() != 0)
            .map(row -> row.x() + "," + row.z() + " " + row.faceMask())
            .toList();

    assertEquals(List.of("-1,1 2", "0,0 10", "1,-1 8", "9,10 5", "10,9 5"), faced);
  }

  @Test
  void claimsEveryCellThatItFills() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    Solution solution = site.solved();
    Solved solved = site.accept(solution);
    site.build(solved);

    var claimed =
        Formation.decode(solution.others().getFirst().data()).claims().stream()
            .flatMap(claim ->
                IntStream.rangeClosed(claim.fromY(), claim.toY())
                    .mapToObj(y -> new Position(claim.x(), y, claim.z())))
            .collect(Collectors.toSet());

    assertEquals(site.changes().keySet(), claimed);
  }

  @Test
  void claimsALegThatEndsInTheAirAndAsksNothingUnderIt() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.types =
        site.types
            .replace(
                "bridge_type std_piers {",
                "bridge_type std_piers {\n  abutments = none floating = yes")
            .replace("part = pier every", "bearing = none down = 4 part = pier every");
    site.ground = (_, _) -> 40;
    Solution solution = site.solved();
    Solved solved = site.accept(solution);
    site.build(solved);

    var formation = Formation.decode(solution.others().getFirst().data());
    var claimed =
        formation.claims().stream()
            .flatMap(claim ->
                IntStream.rangeClosed(claim.fromY(), claim.toY())
                    .mapToObj(y -> new Position(claim.x(), y, claim.z())))
            .collect(Collectors.toSet());

    assertEquals(List.of(), formation.rows());
    assertEquals(site.changes().keySet(), claimed);
  }

  @Test
  void asksNothingOfGroundThatTakesOneOfTheLegsThatEndInTheAir() {
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    site.types =
        site.types
            .replace(
                "bridge_type std_bents {",
                "bridge_type std_bents {\n  abutments = none floating = yes")
            .replace("part = leg every", "bearing = none down = 4 part = leg every");
    site.ground = (_, z) -> z <= -1 ? 63 : 40;

    var formation = Formation.decode(site.solved().others().getFirst().data());

    assertEquals(List.of(), formation.rows());
  }

  @Test
  void holdsTheGroundUnderACarriedDeckButInTheColumnsThatItsElementHolds() {
    BridgeSite site = BridgeSite.straight("std_bents", 40).valley(40);
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 7L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");

    var alone = rows(site.solved());
    var held = Formation.builder();
    for (int z = -3; z <= 3; z++) {
      held.column(13, z, 63, 9);
    }
    // A road that claims cells of its own has a formation of the newest version.
    held.hold(13, 0, 64, 64, new BlockState("minecraft:air", Map.of()));
    var file = new ByteArrayOutputStream();
    assertDoesNotThrow(() -> held.writeTo(file));
    site.roadFiles.put("formation", ByteBuffer.wrap(file.toByteArray()));
    var beside = rows(site.solved());

    assertEquals("[-4, -3, -2, -1, 1, 2, 3, 4]", across(alone.get(13)).toString());
    assertEquals("[-4, 4]", across(beside.get(13)).toString());
    assertEquals(alone.get(14), beside.get(14));
  }

  @Test
  void givesAClimbingPathTheSameRowsFromEitherEnd() {
    BridgeSite up = BridgeSite.straight("std_bents", 60);
    // A mound under the highest support, taller than the deck's lower end.
    up.ground = (x, _) -> x <= 0 ? 63 : x >= 60 ? 73 : x >= 45 && x <= 52 ? 67 : 40;
    up.bridge.put("path", List.of(new Position(0, 64, 0), new Position(60, 74, 0)));
    var from = rows(up.solved());

    up.bridge.put("path", List.of(new Position(60, 74, 0), new Position(0, 64, 0)));

    assertEquals(from, rows(up.solved()));
  }

  @Test
  void holdsSoilAsGroundAndKeepsTheRowOfAnAbutmentThatAFootingReachesInto() {
    // A beam rests on a bearing at each end, whose footing shares columns with the abutment.
    BridgeSite site = BridgeSite.straight("std_beam", 14);
    for (long z = -3; z <= 3; z++) {
      for (long x = -3; x <= 17; x++) {
        site.blocks.put(new Position(x, 41, z), "minecraft:dirt");
      }
    }

    var rows = rows(site.solved());

    assertEquals(
        List.of("-1 at 63 clear 9", "0 at 63 clear 9", "1 at 63 clear 9", "2 at 41 clear 22"),
        heights(rows.get(0)));
    assertEquals(
        List.of("-1 at 41 clear 22", "0 at 41 clear 22", "1 at 41 clear 22", "2 at 41 clear 22"),
        heights(rows.get(1)));
  }

  /// A bridge of a type with no braces, which the stand-in Engine lays whole, over rock at 40
  /// unless the test raises it. The deck is at 64 and its abutments hold the rows from -1 to 1.
  private static BridgeSite over(String type, long length, String supports) {
    BridgeSite site = BridgeSite.straight(type, length);
    site.types +=
        """
        bridge_type %s {
          guides = [{ name = edge side = both }]
          supports = [%s]
        }
        """
            .formatted(type, supports);
    return site;
  }

  private static List<String> held(int height, int clear, int... across) {
    return Arrays.stream(across).mapToObj(z -> z + " at " + height + " clear " + clear).toList();
  }

  @Test
  void holdsTheRockThatTakesAWholeSupportAtAFixedPlace() {
    BridgeSite site =
        over(
            "low",
            40,
            """
            { part = bearing at = 0 side = both across = 2 footing = footing },
            { part = bearing at = 1 side = both across = 2 footing = footing }
            """);
    site.ground = (x, _) -> x <= 8 || x >= 32 ? 63 : 40;

    Solution solution = site.solved();

    assertTrue(solution.summary().contains("the ground takes every leg"), solution.summary());
    var rows = rows(solution);
    // The deck lies on the banks, and rests in every column of it there.
    assertEquals(
        "[0, 1, 2, 3, 4, 5, 6, 7, 8, 32, 33, 34, 35, 36, 37, 38, 39, 40]",
        rows.keySet().toString());
    assertEquals(held(63, 0, -4, -3, -2, -1, 0, 1, 2, 3, 4), heights(rows.get(1)));
    assertEquals(heights(rows.get(1)), heights(rows.get(39)));
    assertEquals(held(63, 0, -1, 0, 1), heights(rows.get(5)));
  }

  @Test
  void holdsTheGroundThatTheDeckLiesOnWhereNothingStandsOnIt() {
    BridgeSite piers = BridgeSite.straight("std_piers", 40);
    piers.ground = (x, _) -> x >= 14 && x <= 36 ? 63 : 40;
    BridgeSite bare = over("slab", 40, "");
    bare.types = bare.types.replace("bridge_type slab {", "bridge_type slab {\n  abutments = none");
    bare.ground = piers.ground;

    for (BridgeSite site : List.of(piers, bare)) {
      assertEquals(held(63, 0, -1, 0, 1), heights(rows(site.solved()).get(20)));
    }
    piers.bridge.put("gaps", List.of(Map.of("from", 19L, "to", 21L)));
    assertNull(rows(piers.solved()).get(20));
  }

  @Test
  void holdsTheGroundThatTakesTheLegsWhereTheDeckReachesPastIt() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.bridge.put("width", 5L);
    site.ground = (_, z) -> Math.abs(z) <= 1 ? 63 : 40;

    var rows = rows(site.solved());

    // At a place that only the legs' ground holds, the deck rests on the middle of its columns.
    assertEquals(held(63, 0, -1, 0, 1), heights(rows.get(9)));
  }

  @Test
  void holdsTheRockThatTakesOneLegOfASupport() {
    BridgeSite site =
        over("one", 24, "{ part = pier at = 1/2 side = both across = 2 footing = footing }");
    site.ground = (_, z) -> z > 0 ? 63 : 40;

    var rows = rows(site.solved());

    var expected = new ArrayList<>(held(40, 23, -4, -3, -2, -1));
    expected.addAll(held(63, 0, 1, 2, 3, 4));
    assertEquals(expected, heights(rows.get(11)));
  }

  @Test
  void holdsTheRockThatTakesTheEndOfACap() {
    BridgeSite site =
        over("capped", 24, "{ part = pier at = 1/2 side = both cap = cap cap_out = 8 }");
    site.ground = (_, z) -> z >= 7 ? 63 : 40;

    var rows = rows(site.solved());

    assertTrue(heights(rows.get(11)).containsAll(held(63, 0, 7, 8, 9)), rows.get(11).toString());
    assertTrue(across(rows.get(11)).stream().noneMatch(z -> z > 2 && z < 7), rows.toString());
  }

  /// The rock takes the right leg whole and stands over the soffit. The column of its footing that
  /// is under the deck has no row, as none there has, and those beside the deck are held at the top
  /// of the rock and not at the deck's height.
  @Test
  void holdsTheTopOfAHillThatTakesALegButAsksNothingUnderTheDeck() {
    BridgeSite site =
        over("one", 24, "{ part = pier at = 1/2 side = both across = 2 footing = footing }");
    site.ground = (_, z) -> z > 0 ? 70 : 40;

    var rows = rows(site.solved());

    var expected = new ArrayList<>(held(40, 23, -4, -3, -2, -1));
    expected.addAll(held(70, 0, 2, 3, 4));
    assertEquals(expected, heights(rows.get(11)));
  }

  /// A search from the deck's height would hold the ground under what the rock carries, and an
  /// earthwork would cut the rest away.
  @Test
  void holdsTheRockThatTakesATowerAtTheTopOfTheRockOverTheDeck() {
    BridgeSite site = over("mast", 40, "{ part = pier at = 1/2 side = both across = 2 rise = 6 }");
    site.ground = (x, _) -> x >= 16 && x <= 24 ? 75 : 40;

    var rows = rows(site.solved());

    assertTrue(
        heights(rows.get(20)).containsAll(held(75, 0, -3, -2, 2, 3)), rows.get(20).toString());
  }

  /// The shelf has air under it, at the deck's height too, so only the height that the tower
  /// reaches tells that the ground takes it there.
  @Test
  void holdsTheTopOfAShelfOfRockThatTakesATower() {
    BridgeSite site = over("mast", 40, "{ part = pier at = 1/2 side = both across = 2 rise = 6 }");
    for (long x = 16; x <= 24; x++) {
      for (long z = -3; z <= 3; z++) {
        for (long y = 68; y <= 75; y++) {
          if (Math.abs(z) >= 2) {
            site.blocks.put(new Position(x, y, z), "minecraft:stone");
          }
        }
      }
    }
    site.ground = (_, _) -> 40;

    var rows = rows(site.solved());

    assertTrue(
        heights(rows.get(20)).containsAll(held(75, 0, -3, -2, 2, 3)), rows.get(20).toString());
  }

  /// A guide beside the deck in the column of a tower, as the fan has one under its own, does not
  /// make that column one under the deck.
  @Test
  void holdsTheRockThatTakesATowerInTheColumnOfAGuide() {
    BridgeSite site = BridgeSite.straight("guided", 40);
    site.types +=
        """
        bridge_type guided {
          guides = [{ name = edge side = both }, { name = lip side = both across = 1 part = beam }]
          supports = [{ part = pier at = 1/2 side = both across = 2 rise = 6 }]
        }
        """;
    site.ground = (x, _) -> x >= 16 && x <= 24 ? 75 : 40;

    var rows = rows(site.solved());

    assertTrue(
        heights(rows.get(20)).containsAll(held(75, 0, -3, -2, 2, 3)), rows.get(20).toString());
  }

  /// The box that the bridge declares ends at 78, and what the ground does over it is not read.
  @Test
  void asksNothingOfATowerInRockThatReachesTheTopOfTheDeclaredBox() {
    BridgeSite site = over("mast", 40, "{ part = pier at = 1/2 side = both across = 2 rise = 6 }");
    site.ground = (x, _) -> x >= 16 && x <= 24 ? 90 : 40;

    var rows = rows(site.solved());

    assertNull(rows.get(20), () -> rows.toString());
  }

  private static List<Integer> across(List<Formation.Row> rows) {
    return rows.stream().map(Formation.Row::z).toList();
  }
}
