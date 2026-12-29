package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.Places;

/// Writes a bridge as it was read into the text of a kit and the members of a bridge type, with
/// what the summary says of each.
final class BridgeProposal {
  /// The blocks that give light, for the name of a part that has one.
  private static final List<String> LIGHTS =
      List.of("lantern", "torch", "lamp", "glowstone", "shroomlight", "froglight", "end_rod");

  /// The clear blocks over the deck that a type keeps unless it says otherwise.
  private static final int CLEAR = 4;

  private final Shape shape;
  private final Deck deck;
  private final Roles roles = new Roles();
  private final KitText kit;
  private final Guides guides;
  private final List<String> notes = new ArrayList<>();
  private final List<String> sections = new ArrayList<>();
  private final Map<String, String> slots = new LinkedHashMap<>();

  /// The proposal's text.
  ///
  /// @param kit the kit file
  /// @param type each member of the type with its value in the design's syntax
  /// @param notes a line for each thing to know about it
  /// @param trial the kit as the layout reads it
  /// @param blocks each block of the kit, with the states it is written with
  /// @param braces the braces that were found, without those written as part of a section
  /// @param inDeck the blocks of the deck that a section draws there in the deck's place
  record Text(
      String kit,
      Map<String, String> type,
      List<String> notes,
      Kit trial,
      List<BlockState> blocks,
      int braces,
      List<Position> inDeck,
      boolean goesOn) {
    /// The text of one record of a member.
    String record(String member, int index) {
      var records = java.util.regex.Pattern.compile("\\{[^{}]*\\}").matcher(type.get(member));
      for (int i = 0; records.find(); i++) {
        if (i == index) {
          return records.group();
        }
      }
      return member;
    }
  }

  private BridgeProposal(Shape shape) {
    this.shape = shape;
    this.deck = shape.deck();
    this.guides = new Guides(deck, shape.length(), roles);
    var built = new java.util.ArrayList<Position>();
    shape.reading().grid().all().forEach(cell -> built.add(cell.where()));
    this.kit = new KitText(roles, Grid.around(built));
  }

  /// @param usual the default state of each block, by its id
  static Text write(Shape shape, String name, Function<String, BlockState> usual) {
    return write(shape, name, usual, true);
  }

  /// @param mayGoOn whether a fixed spacing may stand supports past the last one found
  static Text write(Shape shape, String name, Function<String, BlockState> usual, boolean mayGoOn) {
    BridgeProposal proposal = new BridgeProposal(shape);
    proposal.asWritten(usual);
    return proposal.write(name, mayGoOn);
  }

  /// A kit's sections and braces are turned to the way the line runs, and what guides, supports,
  /// caps and walls are made of is laid as written. Where the latter point some way, the summary
  /// says for which line they are right.
  private void asWritten(Function<String, BlockState> usual) {
    var states = new ArrayList<BlockState>();
    shape.members().forEach(member -> states.add(member.state()));
    shape.abutments().forEach(abutment -> states.add(abutment.block()));
    for (Support support : shape.supports()) {
      for (Leg leg : support.legs()) {
        states.add(leg.block());
        if (leg.cap() != null) {
          states.add(leg.cap().block());
        }
        if (leg.footing() != null) {
          states.add(leg.footing().block());
        }
      }
    }
    if (states.stream().anyMatch(state -> Turned.directed(state, usual.apply(state.block())))) {
      notes.add(
          "Blocks with a direction in guides, supports, caps and walls are written as they stood,"
              + " so they are right for a line that runs along "
              + (shape.reading().course().eastward() ? "x" : "z")
              + ", as the found one does.");
    }
  }

  private Text write(String name, boolean mayGoOn) {
    deck();
    guides.members(shape.members());
    var supports = new TypeSupports(shape, guides, roles, notes, mayGoOn);
    shape.supports().forEach(supports::add);
    var abutments = supports.abutments(shape.abutments());
    int clear = clear();
    var braces = new TypeBraces(deck, guides, supports, kit, clear);
    var crossheads = new LinkedHashMap<List<Integer>, Map<Spot, BlockState>>();
    int kept = 0;
    for (Bracing bracing : shape.braces()) {
      // At supports of a fixed spacing, which a section can say, a crosshead is part of the
      // section.
      Bracing.Crosshead head = bracing.crosshead();
      if (head == null || supports.fixedSpacing(shape.supports().get(head.support())).isEmpty()) {
        braces.add(bracing);
        kept++;
        continue;
      }
      var cells =
          crossheads.computeIfAbsent(
              shape.supports().get(head.support()).stations(), stations -> new TreeMap<>());
      for (int across = head.from(); across <= head.to(); across++) {
        cells.put(new Spot(across, head.height()), head.block());
      }
    }
    List<Position> inDeck = inDeck(supports, crossheads);
    atSupports(supports, crossheads);
    parapet();
    parts();
    notes.addAll(kit.fill());

    var type = new LinkedHashMap<String, String>();
    put(type, "guides", guides.written());
    put(type, "points", guides.points());
    put(type, "supports", supports.records());
    put(type, "sections", sections);
    put(type, "braces", braces.records());
    put(type, "slots", List.copyOf(slots.values()));
    for (String field : abutments) {
      String[] written = field.split(" = ", 2);
      type.put(written[0], written[1]);
    }
    if (clear < CLEAR) {
      type.put("clear_over_deck", Integer.toString(clear));
    }
    return new Text(
        kit.written(name),
        type,
        notes,
        kit.kit(name),
        kit.blocks(),
        kept,
        inDeck,
        supports.goesOn());
  }

  private static void put(Map<String, String> type, String member, List<String> records) {
    if (!records.isEmpty()) {
      type.put(member, "[\n    " + String.join(",\n    ", records) + "\n  ]");
    }
  }

  private void deck() {
    var cells = new java.util.TreeMap<Spot, String>();
    BlockState middle = deck.section().get(new Spot(0, 0));
    deck.section()
        .forEach((spot, state) -> {
          boolean edge = spot.o() == deck.left() || spot.o() == deck.right();
          String word =
              spot.dy() > 0
                  ? "parapet"
                  : spot.dy() == 0 && edge && !state.equals(middle) ? "curb" : "deck";
          cells.put(spot, roles.of(word, state));
        });
    if (shape.points().size() > 2) {
      stepRoles(cells);
    }
    kit.section("deck_" + deck.width(), cells, deck.bay());
  }

  /// A curb can use a different block at the higher side of a step. Give it a step role only where
  /// the same block occurs at every such place and the ordinary curb holds elsewhere. A level copy
  /// then draws the ordinary curb at every station.
  private void stepRoles(Map<Spot, String> cells) {
    Grid grid = shape.reading().grid();
    var steps = new TreeMap<String, BlockState>();
    var inconsistent = new java.util.TreeSet<String>();
    for (var entry : cells.entrySet()) {
      Spot spot = entry.getKey();
      String role = entry.getValue();
      if (!role.startsWith("curb")) {
        continue;
      }
      for (int station = 0; station <= grid.length(); station++) {
        Cell cell = grid.get(station, spot.o(), spot.dy());
        if (cell == null) {
          inconsistent.add(role);
        } else if (grid.stepsDown(station)) {
          BlockState previous = steps.putIfAbsent(role, cell.state());
          if (previous != null && !previous.equals(cell.state())) {
            inconsistent.add(role);
          }
        } else {
          var drawn = requireNonNull(deck.section().get(spot));
          if (!DeckReader.sectionState(grid, cell, drawn).equals(drawn)) {
            inconsistent.add(role);
          }
        }
      }
    }
    steps.forEach((role, state) -> {
      if (!inconsistent.contains(role)
          && !requireNonNull(roles.all().get(role)).equals(Turned.written(state))) {
        roles.of(role + "_step", state);
      }
    });
  }

  /// Adds to the crossheads what goes up into the deck at a support of a fixed spacing: the blocks
  /// under the deck's surface that are not the ones of its section, and that are alike at every
  /// station of the support and at no other.
  ///
  /// @return where those blocks are
  private List<Position> inDeck(
      TypeSupports supports, Map<List<Integer>, Map<Spot, BlockState>> crossheads) {
    var alike = new LinkedHashMap<String, List<Cell>>();
    for (Cell cell : shape.reading().grid().all()) {
      Spot spot = Spot.of(cell.at());
      BlockState usual = deck.section().get(spot);
      if (spot.dy() < 0 && usual != null && !usual.equals(cell.state())) {
        String key = spot.o() + " " + spot.dy() + " " + Turned.written(cell.state());
        alike.computeIfAbsent(key, k -> new ArrayList<>()).add(cell);
      }
    }

    var fixed =
        shape.supports().stream()
            .filter(support -> supports.fixedSpacing(support).isPresent())
            .map(Support::stations)
            .toList();
    var found = new ArrayList<Position>();
    for (List<Cell> cells : alike.values()) {
      List<Integer> stations = cells.stream().map(cell -> cell.at().t()).toList();
      if (fixed.contains(stations)) {
        Cell first = cells.getFirst();
        crossheads
            .computeIfAbsent(stations, key -> new TreeMap<>())
            .put(Spot.of(first.at()), first.state());
        cells.forEach(cell -> found.add(cell.where()));
      }
    }
    return found;
  }

  /// Whether a section has a block where the deck's own section has one under its surface.
  private boolean reaches(Map<Spot, BlockState> cells) {
    return cells.keySet().stream()
        .anyMatch(spot -> spot.dy() < 0 && deck.section().containsKey(spot));
  }

  /// A section for what stands at all the stations of a support's legs, drawn where the type draws
  /// those legs. A crosshead is in the section of what else stands at its stations.
  ///
  /// @param crossheads the cells of the crossheads at each list of stations
  private void atSupports(
      TypeSupports supports, Map<List<Integer>, Map<Spot, BlockState>> crossheads) {
    var sections = new ArrayList<Ornaments.AtSupport>();
    var headed = new java.util.HashSet<Integer>();
    for (Ornaments.AtSupport found : shape.ornaments().sections()) {
      var head = crossheads.remove(shape.supports().get(found.support()).stations());
      var cells = new TreeMap<>(found.cells());
      if (head != null) {
        cells.putAll(head);
        headed.add(sections.size());
      }
      sections.add(new Ornaments.AtSupport(found.support(), cells));
    }
    crossheads.forEach((stations, cells) -> {
      for (int i = 0; i < shape.supports().size(); i++) {
        if (shape.supports().get(i).stations().equals(stations)) {
          headed.add(sections.size());
          sections.add(new Ornaments.AtSupport(i, cells));
          return;
        }
      }
    });

    for (int count = 0; count < sections.size(); count++) {
      Ornaments.AtSupport found = sections.get(count);
      Support support = shape.supports().get(found.support());
      int top = found.cells().keySet().stream().mapToInt(Spot::dy).max().orElse(0);
      String word = headed.contains(count) ? "crosshead" : top < 0 ? "haunch" : "trim";
      var cells = new TreeMap<Spot, String>();
      found
          .cells()
          .forEach((spot, state) ->
              cells.put(new Spot(spot.o(), spot.dy() - top), roles.of(word, state)));
      String name = word + "_" + (count + 1);
      kit.section(name, cells, 1);
      boolean reaches = reaches(found.cells());
      notes.add(
          "What stands at the stations of the supports besides them is the section "
              + name
              + " of the kit, "
              + supports
                  .fixedSpacing(support)
                  .map(spacing -> section(name, support, spacing, top, reaches))
                  .orElseGet(() -> section(name, supports.drawn(support), top)));
    }
  }

  /// Writes the record that draws a section along the whole line at the places of supports of a
  /// fixed spacing, which it follows on a line of any length, and returns what the summary says of
  /// it.
  private String section(
      String name, Support support, String spacing, int height, boolean reaches) {
    String guide = guides.stretch(name + "_line", Fraction.NONE, new Fraction(1, 1), height);
    int thick = support.first().thick();
    sections.add(
        "{ section = "
            + name
            + " follows = "
            + guide
            + " "
            + spacing
            + (thick == 1 ? "" : " long = " + thick)
            + (reaches ? " into_deck = yes" : "")
            + " }");
    return "drawn there.";
  }

  /// Writes the records that draw a section at the stations of a support's legs, and returns what
  /// the summary says of them.
  private String section(String name, List<Leg> legs, int height) {
    int length = shape.length();
    List<SectionPlaces> places = SectionPlaces.of(length, legs);
    for (SectionPlaces place : places) {
      String guide =
          guides.stretch(
              name + "_line",
              new Fraction(place.from(), length),
              new Fraction(place.to(), length),
              height);
      String spacing =
          place.every() == 0
              ? ""
              : " every = "
                  + place.every()
                  + (place.thick() == 1 ? "" : " long = " + place.thick());
      sections.add("{ section = " + name + " follows = " + guide + spacing + " }");
    }
    if (places.isEmpty()) {
      return "which is not placed: no record of a type draws at just those stations.";
    }
    return places.stream().anyMatch(place -> place.every() > 0)
        ? "drawn there. A new bridge of another length may draw it elsewhere or not at all."
        : "drawn there.";
  }

  private void parapet() {
    if (deck.parapet() > 0) {
      String guide = guides.deck(deck.left(), 0);
      slots.put(
          "parapet", "{ name = parapet follows = " + guide + " up = " + deck.parapet() + " }");
    }
  }

  private void parts() {
    var names = new LinkedHashMap<String, Ornaments.Small>();
    for (Ornaments.Small small : shape.ornaments().parts()) {
      boolean lit =
          small.pieces().stream()
              .anyMatch(piece -> LIGHTS.stream().anyMatch(piece.state().block()::contains));
      String name = Roles.named(names, lit ? "lamp" : "finial", small);
      var cells = new ArrayList<String>();
      for (Ornaments.Piece piece : small.pieces()) {
        boolean head = LIGHTS.stream().anyMatch(piece.state().block()::contains);
        String word = lit ? head ? "lamp_head" : "lamp_post" : "finial_block";
        cells.add(
            "{ at = ["
                + piece.forward()
                + ", "
                + piece.up()
                + ", "
                + piece.right()
                + "] role = "
                + roles.of(word, piece.state())
                + " }");
      }
      kit.part(name, cells);
      slot(name, small);
    }
  }

  private void slot(String name, Ornaments.Small small) {
    var first = small.places().getFirst();
    String guide = guides.deck(first.column(), first.height() - 1);
    int mirrored = deck.left() + deck.right() - first.column();
    String spacing =
        spacing(
            small.places().stream()
                .filter(place -> place.height() == first.height())
                .filter(place -> place.column() == first.column() || place.column() == mirrored)
                .map(Ornaments.Place::station)
                .distinct()
                .sorted()
                .toList());
    slots.put(name, "{ name = " + name + " follows = " + guide + " up = 1" + spacing + " }");
    var stations =
        small.places().stream().map(Ornaments.Place::station).distinct().sorted().toList();
    Position at = shape.reading().line(first.station());
    notes.add(
        "A small thing stands in "
            + small.places().size()
            + " places, the first by ("
            + at.x()
            + ", "
            + at.y()
            + ", "
            + at.z()
            + "), at stations "
            + stations
            + ". It is the part "
            + name
            + " of the kit with the slot "
            + name
            + " in the type; a fixtures element places it.");
  }

  /// The fields of a slot's spacing for the stations where its thing stands: an even spacing that
  /// gives just those, else a fixed one where they are one distance apart, else none. Fewer than
  /// three say no spacing.
  private String spacing(List<Integer> stations) {
    if (stations.size() < 3) {
      return "";
    }
    int length = shape.length();
    List<Long> wanted = stations.stream().map(Integer::longValue).toList();
    int bays = stations.size() - 1;
    int near = Math.max(1, (length + bays / 2) / bays);
    if (Places.even(length, near, 1).equals(wanted)) {
      return " every = " + near + " spacing = even";
    }
    int gap = stations.get(1) - stations.get(0);
    for (int i = 2; i < stations.size(); i++) {
      if (stations.get(i) - stations.get(i - 1) != gap) {
        return "";
      }
    }
    return " every = " + gap + " spacing = fixed start = " + stations.getFirst();
  }

  /// The clear blocks over the deck that the type keeps: the usual four, or what the found one
  /// leaves where the type itself draws something lower over the road. Parts, things on the road
  /// and blocks that no rule places are not drawn by it, and lower nothing.
  private int clear() {
    int clear = CLEAR;
    Grid grid = shape.reading().grid();
    for (Cell cell : grid.all()) {
      int across = cell.at().o();
      int height = cell.at().dy();
      if (height > 0
          && height <= clear
          && across > deck.left()
          && across < deck.right()
          && !deck.section().containsKey(Spot.of(cell.at()))
          && grid.drawn(cell.at())) {
        clear = height - 1;
      }
    }
    if (clear < CLEAR) {
      notes.add(
          "clear_over_deck is "
              + clear
              + ", not "
              + CLEAR
              + ": the type itself draws something that low over the road.");
    }
    return clear;
  }
}
