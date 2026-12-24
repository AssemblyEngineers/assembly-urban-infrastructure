package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.LongBinaryOperator;
import java.util.function.LongFunction;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedSupport;

/// Holds what a layout saves about each support, which a summary and a report show to a builder, to
/// the cells that the layout gives for it. The line is straight toward +x at height 64, so a
/// station is an x and an offset across it is a z.
final class SupportRecordTest {
  private static final long FLOOR = 40;
  private static final long NOTHING = Long.MIN_VALUE;

  /// One block of a support.
  private record Block(long x, long y, long z, boolean cap) {}

  /// A ground that bears at the height that `bearing` gives for an x and a z, or nowhere there when
  /// it gives [#NOTHING], and that answers for each wanted middle station with `stand`.
  private static Ground ground(LongBinaryOperator bearing, LongFunction<Ground.Stand> stand) {
    return new Ground() {
      @Override
      public OptionalLong bearing(long x, long z) {
        long height = bearing.applyAsLong(x, z);
        return height == NOTHING ? OptionalLong.empty() : OptionalLong.of(height);
      }

      @Override
      public long surface(long x, long z) {
        return FLOOR;
      }

      @Override
      public Stand stand(SupportPlace place) {
        return stand.apply(place.station());
      }

      @Override
      public int abutment(boolean atStart) {
        return 1;
      }

      @Override
      public boolean fallsAway(long x, long z, long top) {
        return false;
      }
    };
  }

  private static TypeLayout lay(String name, long length, Ground ground) {
    Map<String, Element> types = TypeText.read(TypeSources.library());
    StructureType type =
        StructureType.read(TypeSite.problem(types), new Name(name), StructureType.Kind.BRIDGE);
    return TypeLayout.lay(
        type,
        new TypeRequest(
            TypeSite.straight(length),
            TypeSite.engine(),
            TypeSite.kit(),
            ground,
            TypeSite.ROLES,
            TypeDeck.section(new Name("deck_5"))));
  }

  /// The blocks that the sweep gives the supports of one record.
  private static List<Block> blocks(TypeLayout layout, int entry, long length) {
    String column = PartClasses.tag(PartClasses.SUPPORT - entry);
    String cap = PartClasses.capTag(PartClasses.SUPPORT - entry);
    var blocks = new ArrayList<Block>();
    for (long x = 0; x <= length; x++) {
      for (Section section : sections(layout, x)) {
        // A key of an odd station has tags one letter longer.
        String tag = section.part().tag().replaceAll("x$", "");
        if (tag.equals(column) || tag.equals(cap)) {
          for (long y = section.up(); y <= section.toUp(); y++) {
            blocks.add(new Block(x, 64 + y, section.across(), tag.equals(cap)));
          }
        }
      }
    }
    return blocks;
  }

  private static List<Section> sections(TypeLayout layout, long station) {
    List<Section> sections = List.of();
    for (Key key : layout.line().sweep().keys()) {
      if (((Place.Station) key.at()).index() <= station) {
        sections = key.sections();
      }
    }
    return sections;
  }

  /// The blocks of the layout that belong to one saved support: those of its record within a
  /// footing's reach of its stations, on its side of the line.
  private static List<Block> of(TypeLayout layout, SolvedSupport support, long length) {
    long from = support.outcome() == SolvedSupport.SKIPPED ? support.planned() : first(support);
    long to = support.outcome() == SolvedSupport.SKIPPED ? support.planned() : last(support);
    return blocks(layout, support.entry(), length).stream()
        .filter(block -> block.x() >= from - 1 && block.x() <= to + 1)
        .filter(block -> support.side() != SolvedSupport.LEFT || block.z() < 0)
        .filter(block -> support.side() != SolvedSupport.RIGHT || block.z() > 0)
        .toList();
  }

  private static long first(SolvedSupport support) {
    return support.firstStation();
  }

  private static long last(SolvedSupport support) {
    return support.lastStation();
  }

  /// Compares a standing support with its blocks. One that was left out has no column or footing,
  /// though the cap of the leg on the other side may reach over where it would have stood.
  private static void assertBlocks(TypeLayout layout, SolvedSupport support, long length) {
    List<Block> blocks = of(layout, support, length);
    String told = "record " + support.entry() + " at " + support.planned() + " " + support.side();
    if (support.outcome() == SolvedSupport.SKIPPED) {
      assertEquals(List.of(), blocks.stream().filter(block -> !block.cap()).toList(), told);
      return;
    }

    assertFalse(blocks.isEmpty(), told);
    var lows = blocks.stream().mapToLong(Block::y).summaryStatistics();
    assertEquals(lows.getMin(), support.base(), told + " base");
    assertEquals(lows.getMax(), support.top(), told + " top");
    // The highest blocks under the cap are of the column alone, since a footing stays below.
    long under = blocks.stream().filter(b -> !b.cap()).mapToLong(Block::y).max().orElseThrow();
    var stem = blocks.stream().filter(b -> !b.cap() && b.y() == under).toList();
    var along = stem.stream().mapToLong(Block::x).summaryStatistics();
    var across = stem.stream().mapToLong(Block::z).summaryStatistics();
    assertEquals(along.getMin(), support.firstStation(), told + " first station");
    assertEquals(along.getMax(), support.lastStation(), told + " last station");
    assertEquals(across.getMin(), support.left(), told + " left");
    assertEquals(across.getMax(), support.right(), told + " right");
  }

  /// A saved support as one line: the station the type wants, the one it stands at, its side, its
  /// lowest and highest block, what became of it and why.
  private static String told(SolvedSupport support) {
    String where =
        support.outcome() == SolvedSupport.SKIPPED
            ? "nowhere"
            : "at %d, %d to %d".formatted(support.firstStation(), support.base(), support.top());
    String side = List.of("center", "left", "right").get(support.side());
    String outcome = List.of("placed", "moved", "skipped").get(support.outcome());
    return "%d %s %s %s %s"
        .formatted(support.planned(), side, where, outcome, support.reason())
        .strip();
  }

  private static void assertSaved(TypeLayout layout, long length, String... expected) {
    for (SolvedSupport support : layout.line().supports()) {
      assertBlocks(layout, support, length);
    }
    assertEquals(
        List.of(expected), layout.line().supports().stream().map(SupportRecordTest::told).toList());
  }

  @Test
  void bentsSaveWhereEachLegStandsAndWhyOneMovedOrWasLeftOut() {
    // The ground is 5 higher from the line to the right, and higher than the legs at one of them.
    // Both footings reach the column of the line itself.
    Ground ground =
        ground(
            (x, z) -> z > 0 && x >= 30 && x <= 33 ? 63 : z >= 0 ? FLOOR + 5 : FLOOR,
            station -> station == 17 ? Ground.Stand.moved(2, "over_road") : Ground.Stand.here());

    assertSaved(
        lay("std_bents", 48, ground),
        48,
        "17 left at 18, 41 to 63 moved over_road",
        "17 right at 18, 46 to 63 moved over_road",
        "31 left at 31, 41 to 63 placed",
        "31 right nowhere skipped on_ground");
  }

  @Test
  void piersSaveTheBaseOfTheirLowestFootingAndWhatTheGroundLeavesOut() {
    LongBinaryOperator bearing =
        (x, z) -> {
          if (x >= 8 && x <= 11) {
            return 63;
          }
          if (x == 21) {
            return NOTHING;
          }
          if (x >= 27 && x <= 30) {
            return FLOOR + 10;
          }
          // One corner column of the footing of the last pier, which is moved to stand at 35.
          return x == 37 && z == 2 ? FLOOR - 2 : FLOOR;
        };
    Ground ground =
        ground(
            bearing,
            station -> station == 38 ? Ground.Stand.moved(-3, "built") : Ground.Stand.here());

    assertSaved(
        lay("std_piers", 48, ground),
        48,
        "10 center nowhere skipped on_ground",
        "20 center nowhere skipped no_bearing",
        "28 center at 28, 51 to 63 placed",
        "38 center at 35, 39 to 63 moved built");
  }

  @Test
  void theBearingsOfABeamSaveThatTheyStandUnderTheBeam() {
    Ground ground =
        ground(
            (_, _) -> FLOOR,
            station ->
                station == 1 ? Ground.Stand.moved(2, "no_bearing") : Ground.Stand.out("keep"));

    assertSaved(
        lay("std_beam", 14, ground),
        14,
        "1 center at 2, 41 to 61 moved no_bearing",
        "13 center nowhere skipped keep");
  }
}
