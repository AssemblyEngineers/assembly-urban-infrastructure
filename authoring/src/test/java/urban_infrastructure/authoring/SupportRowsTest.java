package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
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
  void takesTheLaterRecordsMoveForTwoSupportsWithOneAt() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type paired {
              guides = [{ name = g side = both across = 1 to = 1/2 part = beam }]
              points = [{ guide = g at = 0 }, { guide = g at = 1 across = 3 }]
              supports = [
                { part = bearing at = 1/2 to = g side = left across = 1 },
                { part = bearing at = 1/2 to = g side = right across = 1 }
              ]
            }
            """);
    TypeRequest request = request(64, DECKS.getFirst(), Ground.level(FLOOR));
    SupportRows rows = SupportRows.of(type(types, "paired"), request);

    assertEquals(Map.of(Ratio.of(1, 2), -2), rows.felt(Map.of(0, -1, 1, -2)));
  }

  @Test
  void leavesRoomForASupportThatAGuideSwingsToEitherSide() {
    for (int across : new int[] {-9, 9}) {
      // The guide swings only past the middle of the pier at the last place it can be asked at, so
      // no row holds a leg that far out.
      Map<String, Element> types =
          TypeText.read(
              """
              bridge_type swung {
                guides = [{ name = g part = beam }]
                points = [
                  { guide = g at = 0 }, { guide = g at = 63/64 }, { guide = g at = 1 across = %d }
                ]
                supports = [{ part = pier at = 1/2 to = g side = both across = 1 long = 3 wide = 1 }]
              }
              """
                  .formatted(across));
      TypeRequest request = request(64, DECKS.getFirst(), Ground.level(FLOOR));

      assertEquals(12, SupportRows.of(type(types, "swung"), request).reach(), "across " + across);
    }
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
  void reachesAsFarAsTheEndOfABraceAndAsASectionBesideTheDeck() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type braced {
              abutment = stone
              guides = [{ name = a side = both across = 1 }, { name = b side = both across = 1 }]
              braces = [{ brace = x from = a to = b from_across = 6 every = 4 }]
            }

            bridge_type inward {
              abutment = stone
              guides = [{ name = a side = both across = 4 }]
              braces = [{ brace = x from = a to = a from_across = -3 to_across = -3 every = 4 }]
            }

            bridge_type drawn {
              abutment = stone
              guides = [{ name = a side = both across = 1 }]
              sections = [{ section = box_3 follows = a across = 4 }]
            }

            bridge_type spanned {
              guides = [{ name = a side = both across = 1 over = span }]
              supports = [{ part = pier every = 8 }]
              sections = [{ section = box_3 follows = a across = 4 }]
            }
            """);
    TypeRequest request = request(64, DECKS.getFirst(), Ground.level(FLOOR));

    // The deck is 5 wide, so the column of a guide beside it is 3 from the line.
    assertEquals(9, SupportRows.of(type(types, "braced"), request).reach());
    assertEquals(3, SupportRows.of(type(types, "inward"), request).reach());
    assertEquals(8, SupportRows.of(type(types, "drawn"), request).reach());
    assertEquals(8, SupportRows.of(type(types, "spanned"), request).reach());

    // Beside a host's deck, 7 wide, an end can be moved outward off it.
    TypeRequest carried = request(64, DECKS.getLast(), Ground.level(FLOOR));
    assertEquals(
        10 + BraceLayout.MOST_MOVED, SupportRows.of(type(types, "braced"), carried).reach());
  }

  @Test
  void aSingleBlockOverTheSpansCountsInTheReachAndTheTop() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type lit {
              guides = [{ name = a side = both across = 1 over = span up_middle = 14 }]
              supports = [{ part = pier every = 8 }]
              sections = [{ part = lamp follows = a across = 4 up = 2 }]
            }
            """);
    TypeRequest request = request(64, DECKS.getFirst(), Ground.level(FLOOR));

    SupportRows asked = SupportRows.of(type(types, "lit"), request);

    assertEquals(7, asked.reach());
    assertEquals(80, asked.unlaidTop());
  }

  @Test
  void nothingThatFollowsTheSupportsIsAboveTheTopItGivesForThem() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type piered {
              supports = [{ part = pier every = 8 }]
            }

            bridge_type arched {
              guides = [{ name = a side = both across = 1 over = span up_middle = 14 part = rib }]
              supports = [{ part = pier every = 8 }]
            }

            bridge_type capped {
              guides = [{ name = a side = both across = 1 over = span up_middle = 14 }]
              supports = [{ part = pier every = 8 }]
              sections = [{ section = box_3 follows = a up = 2 }]
            }

            bridge_type braced {
              abutment = stone
              guides = [{ name = a side = both across = 1 up = 9 }]
              braces = [{ brace = x from = a to = a to_up = 4 every = 4 }]
            }

            bridge_type masted {
              guides = [{ name = a side = both across = 1 }]
              supports = [{ name = mast part = pier at = 1/2 side = both across = 2 rise = 6 }]
              braces = [{ brace = x from = mast from_up = 3 to = a reach = 1/8 }]
            }

            bridge_type sunk {
              guides = [{ name = a side = both across = 1 over = span up = 30 share = -1/4 part = rib }]
              supports = [{ part = pier every = 8 }]
            }

            bridge_type towered {
              guides = [{ name = a side = both across = 1 up = 1 }]
              supports = [{ part = pier at = 1/2 to = a side = both across = 1 rise = 20 }]
            }
            """);
    TypeRequest level = request(64, DECKS.getFirst(), Ground.level(FLOOR));
    // Climbs from 64 to 72.
    var climbing =
        new TypeRequest(
            TypeSite.line(
                List.of(new Position(0, 64, 0), new Position(64, 72, 0)), List.of(0L, 0L)),
            TypeSite.engine(),
            TypeSite.kit(),
            Ground.level(FLOOR),
            TypeSite.ROLES,
            DECKS.getFirst());

    // Directly under the deck, at its highest station.
    assertEquals(71, SupportRows.of(type(types, "piered"), climbing).unlaidTop());
    assertEquals(78, SupportRows.of(type(types, "arched"), level).unlaidTop());
    assertEquals(80, SupportRows.of(type(types, "capped"), level).unlaidTop());
    assertEquals(77, SupportRows.of(type(types, "braced"), level).unlaidTop());
    assertEquals(73, SupportRows.of(type(types, "masted"), level).unlaidTop());
    // A guide whose share is negative is highest over its shortest span.
    assertEquals(94, SupportRows.of(type(types, "sunk"), level).unlaidTop());
    // A leg that stands over its guide is as high as the guide and its rise.
    assertEquals(85, SupportRows.of(type(types, "towered"), level).unlaidTop());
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
  void theRowsOfSupportsWithAStartHoldWhatTheLayoutLays() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type started {
              supports = [{ part = pier every = 12 spacing = fixed start = 5 long = 3 }]
            }
            """);
    for (TypeDeck deck : DECKS) {
      assertRows(types, "started", 64, deck);
    }
    Supports.Row row =
        SupportRows.of(type(types, "started"), request(64, DECKS.getFirst(), Ground.level(FLOOR)))
            .rows()
            .getFirst();
    assertEquals(new Supports.Every(12, 6, OptionalLong.of(5)), row.spacing());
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

  /// Hangers beside the deck to lines that are not built, one over it and one under it, and a
  /// section farther out and lower still.
  private static final String HUNG =
      """
      bridge_type hung {
        abutment = stone
        guides = [
          { name = edge side = both across = 1 },
          { name = high side = both across = 1 up = 5 },
          { name = low side = both across = 1 up = -6 },
          { name = walk side = both across = 3 up = -9 }
        ]
        braces = [
          { brace = hanger from = edge to = high every = 8 },
          { brace = hanger from = edge to = low every = 8 }
        ]
        sections = [ { section = deck_1 follows = walk } ]
      }
      """;

  @Test
  void theColumnsReachTheSectionsAndTheBracesBetweenGuides() {
    TypeRequest request = request(32, DECKS.getFirst(), Ground.level(FLOOR));

    SupportRows rows = SupportRows.of(type(TypeText.read(HUNG), "hung"), request);

    // The deck of 5 reaches 2 to each side, so the braces are 3 from the line and the section 5.
    assertEquals(58, lowestAt(rows.lowest(), 3));
    assertEquals(55, lowestAt(rows.lowest(), 5));
    assertEquals(
        69,
        rows.highest().entrySet().stream()
            .filter(column -> column.getKey().z() == 3)
            .mapToLong(Map.Entry::getValue)
            .max()
            .orElseThrow());
  }

  /// A beam 3 blocks over the deck, whose line is at 64.
  @Test
  void aBeamThatIsNotLaidIsNotTheHighestBlockOfItsColumns() {
    String beam =
        """
        bridge_type beamed {
          abutment = stone
          guides = [{ name = a side = both up = 3 }]
          braces = [{ brace = x from = a to = a to_side = opposite every = 4 %s }]
        }
        """;

    for (var expected : Map.of("", 67L, "clear_over_deck = 4", 64L).entrySet()) {
      var types = TypeText.read(beam.formatted(expected.getKey()));
      SupportRows rows =
          SupportRows.of(type(types, "beamed"), request(32, DECKS.getFirst(), Ground.level(FLOOR)));

      long highest =
          rows.highest().entrySet().stream()
              .filter(column -> column.getKey().z() == 0)
              .mapToLong(Map.Entry::getValue)
              .max()
              .orElseThrow();
      assertEquals(expected.getValue(), highest, expected.getKey());
    }
  }

  private static long lowestAt(Map<Position, Long> columns, int z) {
    return columns.entrySet().stream()
        .filter(column -> column.getKey().z() == z)
        .mapToLong(Map.Entry::getValue)
        .min()
        .orElseThrow();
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

  /// A guide at the edge of a carried deck 7 wide, whose points swing it out by 5 halfway.
  private static final String SWUNG =
      """
      bridge_type swung {
        guides = [{ name = a side = both across = 1 part = parapet }]
        points = [{ guide = a at = 0 }, { guide = a at = 1/2 across = 5 }, { guide = a at = 1 }]
        supports = [{ part = pier at = 1/2 to = a side = both across = 1 long = 1 wide = 1 }]
      }

      bridge_type tied {
        abutment = stone
        guides = [{ name = a side = both across = 1 }]
        points = [{ guide = a at = 0 }, { guide = a at = 1/2 across = 5 }, { guide = a at = 1 }]
        braces = [{ brace = x from = a to = a every = 4 }]
      }

      bridge_type ended {
        guides = [{ name = a side = both across = 1 from = 1/4 to = 3/4 part = parapet }]
        points = [{ guide = a at = 0 }, { guide = a at = 1 across = 8 }]
        supports = [
          { part = pier at = 1/2 to = a side = both across = 1 long = 1 wide = 1 },
          { part = pier at = 3/4 within = 8 to = a side = both across = 1 long = 1 wide = 1 },
          { part = pier at = 1/4 within = 8 to = a side = both across = 1 long = 1 wide = 1 }
        ]
      }

      bridge_type still {
        guides = [{ name = a side = both across = 1 from = 1/4 to = 3/4 part = parapet }]
        supports = [{ part = pier at = 3/4 to = a side = both across = 1 long = 1 wide = 1 }]
      }

      bridge_type peaked {
        guides = [{ name = a side = both across = 1 part = parapet }]
        points = [{ guide = a at = 0 }, { guide = a at = 3/8 across = 8 }, { guide = a at = 1 }]
        supports = [{ part = pier at = 1/2 to = a side = both across = 4 long = 1 wide = 1 }]
      }
      """;

  @Test
  void reachesAsFarAsTheEndOfABraceOnASupportThatAGuideTakesOut() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type stood {
              guides = [{ name = a side = both across = 1 }]
              points = [{ guide = a at = 0 across = 5 }, { guide = a at = 1 across = 5 }]
              supports = [{ name = s part = pier at = 1/2 to = a side = both across = 1 long = 1
                wide = 1 }]
              braces = [{ brace = x from = s to = a from_across = 3 at = 1/2 }]
            }

            bridge_type written {
              guides = [{ name = a side = both across = 6 }]
              supports = [{ name = s part = pier at = 1/2 to = a side = both across = 6 long = 1
                wide = 1 }]
              braces = [{ brace = x from = s to = a from_across = 3 at = 1/2 }]
            }
            """);
    TypeRequest request = request(64, DECKS.getLast(), Ground.level(FLOOR));

    assertEquals(
        SupportRows.of(type(types, "written"), request).reach(),
        SupportRows.of(type(types, "stood"), request).reach());
  }

  private static List<Supports.Across> pair(long out) {
    return List.of(new Supports.Across(-out, -out), new Supports.Across(out, out));
  }

  @Test
  void aSupportIsAskedWithTheMoveThatItWouldMakeAndThoseOfTheOthers() {
    Map<String, Element> types = TypeText.read(SWUNG);
    TypeRequest request = request(64, DECKS.getLast(), Ground.level(FLOOR));
    SupportRows rows = SupportRows.of(type(types, "ended"), request);

    // The guide's start moves with the support at 1/4, which stays at that end of it.
    Supports.Row end = rows.rows().get(2);
    assertEquals(end.at(16).legs(), end.at(20).legs());
    // Halfway along the guide, and two thirds of the way once its end has moved back 8.
    assertEquals(pair(8), rows.rows().getFirst().at(32).legs());
    assertEquals(pair(9), rows.rows(Map.of(1, -8)).getFirst().at(32).legs());
  }

  @Test
  void onlyAMoveOfAnEndOfASwingingGuideIsFelt() {
    Map<String, Element> types = TypeText.read(SWUNG);
    TypeRequest request = request(64, DECKS.getLast(), Ground.level(FLOOR));
    SupportRows rows = SupportRows.of(type(types, "ended"), request);

    assertEquals(Map.of(), rows.felt(Map.of(0, 3)));
    assertEquals(Map.of(Ratio.of(3, 4), -8), rows.felt(Map.of(0, 3, 1, -8)));
    SupportRows still = SupportRows.of(type(types, "still"), request);
    assertEquals(Map.of(), still.felt(Map.of(0, -8)));
  }

  @Test
  void reachesAsFarAsALegUnderTheOutermostPointThoughNoStationIsThere() {
    Map<String, Element> types = TypeText.read(SWUNG);
    TypeRequest request = request(4, DECKS.getLast(), Ground.level(FLOOR));

    assertEquals(15, SupportRows.of(type(types, "peaked"), request).reach());
  }

  @Test
  void reachesAsFarAsASectionAlongAGuideOverTheSpansThatSwingsOut() {
    Map<String, Element> types =
        TypeText.read(
            """
            bridge_type swept {
              guides = [{ name = a side = both across = 1 over = span }]
              points = [{ guide = a at = 0 }, { guide = a at = 1/2 across = 5 },
                { guide = a at = 1 }]
              supports = [{ part = pier every = 8 }]
              sections = [{ section = box_3 follows = a across = 4 }]
            }
            """);

    // 8 without the points, as in `spanned` above, and 5 more with them.
    assertEquals(
        13,
        SupportRows.of(type(types, "swept"), request(64, DECKS.getFirst(), Ground.level(FLOOR)))
            .reach());
  }

  @Test
  void reachesAsFarAsTheSwingOfAGuide() {
    Map<String, Element> types = TypeText.read(SWUNG);
    TypeRequest request = request(64, DECKS.getLast(), Ground.level(FLOOR));

    assertEquals(9, SupportRows.of(type(types, "swung"), request).reach());
    assertEquals(9 + BraceLayout.MOST_MOVED, SupportRows.of(type(types, "tied"), request).reach());
  }

  @Test
  void theLegsOfARowUnderASwungGuideMoveWithIt() {
    Map<String, Element> types = TypeText.read(SWUNG);
    TypeRequest request = request(64, DECKS.getLast(), Ground.level(FLOOR));

    Supports.Row row = SupportRows.of(type(types, "swung"), request).rows().getFirst();

    assertEquals(List.of(new Supports.Across(-4, -4), new Supports.Across(4, 4)), row.legs());
    assertEquals(row.legs(), row.at(0).legs());
    assertEquals(
        List.of(new Supports.Across(-9, -9), new Supports.Across(9, 9)), row.at(32).legs());
  }
}
