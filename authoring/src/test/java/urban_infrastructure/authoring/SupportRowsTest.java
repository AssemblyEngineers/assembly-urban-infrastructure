package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedSupport;

/// Compares the rows of a type's supports with the columns that `TypeLayout` lays for it.
final class SupportRowsTest {
  private static final long FLOOR = 40;

  private static final List<TypeDeck> DECKS =
      List.of(TypeDeck.section(new Name("deck_5")), TypeDeck.carried(7, 1));

  /// A beam bridge whose beam runs down from its start to its end.
  private static final String LEANING =
      """
      bridge_type leaning {
        guides = [
          { name = edge side = both },
          { name = beam base = soffit up = -1 up_end = -4 wide = 2 deep = 2 part = beam }
        ]
        supports = [
          { part = bearing at = 0 to = beam footing = footing },
          { part = bearing at = 1 to = beam footing = footing }
        ]
      }
      """;

  private static TypeRequest request(long length, TypeDeck deck, Ground ground) {
    return new TypeRequest(
        TypeSite.straight(length), TypeSite.engine(), TypeSite.kit(), ground, TypeSite.ROLES, deck);
  }

  private static StructureType type(Map<String, Element> types, String name) {
    return StructureType.read(TypeSite.problem(types), new Name(name), StructureType.Kind.BRIDGE);
  }

  /// The cells of the supports of a layout along the straight line toward +x, read from the keys of
  /// its sweep. Their parts are tagged by the record they come from.
  private static Set<Position> laid(TypeLayout layout, int records, long length) {
    Set<String> tags =
        IntStream.range(0, records)
            .mapToObj(entry -> PartClasses.tag(PartClasses.SUPPORT - entry))
            .collect(Collectors.toSet());
    var cells = new HashSet<Position>();
    for (long station = 0; station <= length; station++) {
      for (Section section : sections(layout, station)) {
        if (tags.contains(section.part().tag().replaceAll("[cx]+$", ""))) {
          var across = new Supports.Across(section.across(), section.across());
          fill(cells, station, station, 64 + section.up(), 64 + section.toUp(), across);
        }
      }
    }
    return cells;
  }

  /// The sections of the last key at or before a station.
  private static List<Section> sections(TypeLayout layout, long station) {
    List<Section> sections = List.of();
    for (Key key : layout.line().sweep().keys()) {
      if (((Place.Station) key.at()).index() <= station) {
        sections = key.sections();
      }
    }
    return sections;
  }

  /// Fills stations, heights and offsets, all ends included, on the straight line toward +x.
  private static void fill(
      Set<Position> cells, long from, long to, long bottom, long top, Supports.Across across) {
    for (long x = from; x <= to; x++) {
      for (long y = bottom; y <= top; y++) {
        for (long z = across.from(); z <= across.to(); z++) {
          cells.add(new Position(x, y, z));
        }
      }
    }
  }

  /// The cells that the rows say each standing support of a layout holds, over a floor.
  private static Set<Position> told(TypeLayout layout, List<Supports.Row> rows, long length) {
    var cells = new HashSet<Position>();
    for (SolvedSupport support : layout.line().supports()) {
      Supports.Row row = rows.get(support.entry());
      Supports.Across leg =
          row.legs().get(support.side() == SolvedSupport.RIGHT && row.legs().size() == 2 ? 1 : 0);
      int first = support.firstStation();
      int last = support.lastStation();
      int middle = first + (row.thick() - 1) / 2;
      long top = row.top().applyAsLong(middle);
      long foot = FLOOR + 1;
      if (row.footingDeep() > 0) {
        fill(
            cells,
            Math.max(0, first - row.footingOut()),
            Math.min(length, last + row.footingOut()),
            foot,
            FLOOR + row.footingDeep(),
            new Supports.Across(leg.from() - row.footingOut(), leg.to() + row.footingOut()));
        foot += row.footingDeep();
      }
      fill(cells, first, last, foot, top, leg);
      row.cap()
          .ifPresent(cap -> {
            long under = cap.top().applyAsLong(middle);
            fill(cells, first, last, under - cap.deep() + 1, under, cap.columns());
          });
      assertEquals(leg.from(), support.left());
      assertEquals(leg.to(), support.right());
      long capped = top + row.cap().map(Supports.Cap::deep).orElse(0L);
      assertEquals(capped, support.top(), "the top at station " + middle);
    }
    return cells;
  }

  private static void assertRows(
      Map<String, Element> types, String name, long length, TypeDeck deck) {
    TypeRequest request = request(length, deck, Ground.level(FLOOR));
    StructureType type = type(types, name);
    List<Supports.Row> rows = SupportRows.of(type, request).rows();
    TypeLayout layout = TypeLayout.lay(type, request);

    assertEquals(
        told(layout, rows, length),
        laid(layout, rows.size(), length),
        name + " over " + deck.toString());
  }

  @Test
  void reachesAsFarAsTheFurthestOfTheDeckTheGuidesAndTheCaps() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type plain {
              supports = [{ part = pier every = 8 }]
            }

            bridge_type railed {
              guides = [{ name = rail side = both across = 3 part = parapet }]
              supports = [{ part = pier every = 8 }]
            }

            bridge_type capped {
              supports = [{ part = pier every = 8 cap = cap cap_out = 5 }]
            }
            """);
    TypeRequest request = request(64, DECKS.getLast(), Ground.level(FLOOR));

    // The carried deck is 7 wide.
    assertEquals(3, SupportRows.of(type(types, "plain"), request).reach());
    assertEquals(6, SupportRows.of(type(types, "railed"), request).reach());
    assertEquals(8, SupportRows.of(type(types, "capped"), request).reach());
  }

  @Test
  void theRowsOfPiersHoldWhatTheLayoutLays() {
    Map<String, Element> types = TypeText.read(TypeSources.library());
    for (TypeDeck deck : DECKS) {
      assertRows(types, "std_piers", 64, deck);
    }
    List<Supports.Row> rows =
        SupportRows.of(type(types, "std_piers"), request(64, DECKS.getFirst(), Ground.level(FLOOR)))
            .rows();
    assertEquals(new Supports.Every(8, 4), rows.getFirst().spacing());
    assertEquals(1, rows.size());
  }

  @Test
  void theRowsOfBentsHoldWhatTheLayoutLays() {
    Map<String, Element> types = TypeText.read(TypeSources.library());
    for (TypeDeck deck : DECKS) {
      assertRows(types, "std_bents", 64, deck);
    }
    Supports.Row bent =
        SupportRows.of(type(types, "std_bents"), request(64, DECKS.getFirst(), Ground.level(FLOOR)))
            .rows()
            .getFirst();
    assertEquals(new Supports.Every(12, 6), bent.spacing());
    assertEquals(2, bent.legs().size());
    assertEquals(2, bent.cap().orElseThrow().deep());
  }

  @Test
  void theRowsOfABeamBridgeHoldWhatTheLayoutLays() {
    Map<String, Element> types = TypeText.read(TypeSources.library());
    for (TypeDeck deck : DECKS) {
      assertRows(types, "std_beam", 14, deck);
    }
    List<Supports.Row> rows =
        SupportRows.of(type(types, "std_beam"), request(14, DECKS.getFirst(), Ground.level(FLOOR)))
            .rows();
    assertEquals(new Supports.At(new Rational(0, 1), 4), rows.get(0).spacing());
    assertEquals(new Supports.At(new Rational(1, 1), 4), rows.get(1).spacing());
    // The line is at 64: the deck, then the beam 2 deep, then the bearing's highest block.
    assertEquals(64 - 3, rows.get(0).top().applyAsLong(0));
  }

  @Test
  void theRowsOfACapThatReachesPastTheDeckHoldWhatTheLayoutLays() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type wide_cap {
              guides = [{ name = edge side = both }]
              supports = [
                { part = leg every = 12 side = both cap = cap cap_deep = 2 cap_out = 2 }
              ]
            }
            """);
    for (TypeDeck deck : DECKS) {
      assertRows(types, "wide_cap", 64, deck);
    }
  }

  @Test
  void theLowestBlockOfAColumnCountsTheGuidesThatAreBuilt() {
    Map<String, Element> types = TypeText.read(TypeSources.library());
    Map<Position, Long> lowest =
        SupportRows.of(type(types, "std_beam"), request(14, DECKS.getFirst(), Ground.level(FLOOR)))
            .lowest();

    // The deck is at 64, and the beam 2 wide and 2 deep hangs under its middle.
    assertEquals(
        List.of(64L, 64L, 62L, 62L, 64L),
        IntStream.rangeClosed(-2, 2).mapToObj(z -> lowest.get(new Position(7, 0, z))).toList());
  }

  @Test
  void theHighestBlockOfAColumnIsThatOfItsParapetOrGuideOrCarriedDeck() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type railed {
              guides = [
                { name = edge side = both },
                { name = rail up = 3 part = beam }
              ]
              supports = [{ part = pier every = 8 }]
            }
            """);

    // The deck is at 64 with a parapet on each edge, and the rail runs 3 over its middle.
    assertEquals(
        List.of(65L, 64L, 67L, 64L, 65L),
        acrossAtStation7(
            SupportRows.of(
                    type(types, "railed"),
                    request(14, TypeDeck.section(new Name("full_5")), Ground.level(FLOOR)))
                .highest()));
    SupportRows carried =
        SupportRows.of(
            type(TypeText.read(TypeSources.library()), "std_piers"),
            request(14, TypeDeck.carried(5, 2), Ground.level(FLOOR)));
    assertEquals(List.of(63L, 63L, 63L, 63L, 63L), acrossAtStation7(carried.lowest()));
    assertEquals(List.of(64L, 64L, 64L, 64L, 64L), acrossAtStation7(carried.highest()));
  }

  @Test
  void theColumnsOfACarriedDeckThatTheWalkMissesOnASharpBendAreCounted() {
    // The line turns back past a right angle, where the band of the deck is wider than the walk.
    StructureLine line =
        TypeSite.line(
            List.of(new Position(0, 64, 0), new Position(20, 64, 0), new Position(4, 64, 20)),
            List.of(0L, 0L, 0L));
    var request =
        new TypeRequest(
            line,
            TypeSite.engine(),
            TypeSite.kit(),
            Ground.level(FLOOR),
            TypeSite.ROLES,
            TypeDeck.carried(7, 1));
    SupportRows rows =
        SupportRows.of(type(TypeText.read(TypeSources.library()), "std_piers"), request);

    Map<Position, Long> lowest = rows.lowest();

    assertEquals(
        List.of(),
        line.line().cells(7).stream()
            .map(cell -> new Position(cell.at().x(), 0, cell.at().z()))
            .filter(column -> !lowest.containsKey(column))
            .toList());
    assertEquals(lowest.keySet(), rows.highest().keySet());
  }

  private static List<Long> acrossAtStation7(Map<Position, Long> columns) {
    return IntStream.rangeClosed(-2, 2).mapToObj(z -> columns.get(new Position(7, 0, z))).toList();
  }

  @Test
  void aLegOnAGuideIsAskedAtTheHeightTheGuideHasOnceItHasMovedWithTheLeg() {
    Map<String, Element> types = TypeText.read(LEANING);
    Ground level = Ground.level(FLOOR);
    Ground inward =
        new Ground() {
          @Override
          public java.util.OptionalLong bearing(long x, long z) {
            return level.bearing(x, z);
          }

          @Override
          public long surface(long x, long z) {
            return level.surface(x, z);
          }

          @Override
          public Stand stand(SupportPlace place) {
            return Stand.moved(place.entry() == 0 ? 3 : -3, "no_bearing");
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
    TypeRequest request = request(20, DECKS.getFirst(), inward);
    StructureType type = type(types, "leaning");
    List<Supports.Row> rows = SupportRows.of(type, request).rows();

    TypeLayout layout = TypeLayout.lay(type, request);

    assertEquals(told(layout, rows, 20), laid(layout, rows.size(), 20));
    assertEquals(64 - 3, rows.get(0).top().applyAsLong(3));
    assertEquals(64 - 6, rows.get(1).top().applyAsLong(17));
  }
}
