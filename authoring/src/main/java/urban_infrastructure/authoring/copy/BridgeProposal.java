package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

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
  private final KitText kit = new KitText(roles);
  private final Guides guides;
  private final List<String> notes = new ArrayList<>();
  private final List<String> sections = new ArrayList<>();
  private final Map<String, String> slots = new LinkedHashMap<>();

  /// The proposal's text.
  ///
  /// @param kit the kit file
  /// @param type each member of the type with its value in the design's syntax
  /// @param notes a line for each thing to know about it
  record Text(String kit, Map<String, String> type, List<String> notes) {}

  private BridgeProposal(Shape shape) {
    this.shape = shape;
    this.deck = shape.deck();
    this.guides = new Guides(deck, shape.length(), roles);
  }

  static Text write(Shape shape, String name) {
    return new BridgeProposal(shape).write(name);
  }

  private Text write(String name) {
    deck();
    guides.members(shape.members());
    var supports = new TypeSupports(shape, guides, roles, notes);
    shape.supports().forEach(supports::add);
    var abutments = supports.abutments(shape.abutments());
    int clear = clear();
    var braces = new TypeBraces(deck, guides, supports, kit, clear);
    shape.braces().forEach(braces::add);
    atSupports();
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
    return new Text(kit.written(name), type, notes);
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
    kit.section("deck_" + deck.width(), cells, deck.bay());
  }

  /// A section for what stands at a support's stations, along a line that runs over the supports
  /// and ends short of the structure's ends.
  private void atSupports() {
    for (Ornaments.AtSupport found : shape.ornaments().sections()) {
      Support support = shape.supports().get(found.support());
      int top = found.cells().keySet().stream().mapToInt(Spot::dy).max().orElse(0);
      var cells = new java.util.TreeMap<Spot, String>();
      found
          .cells()
          .forEach((spot, state) ->
              cells.put(
                  new Spot(spot.o(), spot.dy() - top),
                  roles.of(top < 0 ? "haunch" : "trim", state)));
      String name = (top < 0 ? "haunch_" : "trim_") + (sections.size() + 1);
      kit.section(name, cells, 1);
      section(name, support, top);
      notes.add(
          "What stands at the stations of the supports besides them is the section "
              + name
              + " of the kit, drawn there.");
    }
  }

  private void section(String name, Support support, int height) {
    int length = shape.length();
    List<Leg> legs = support.legs();
    int thick = support.first().thick();
    if (legs.size() >= 3) {
      int every = (legs.getLast().first() - legs.getFirst().first()) / (legs.size() - 1);
      var from = new Fraction(legs.getFirst().first(), 2L * length);
      var to = new Fraction((long) legs.getLast().last() + length, 2L * length);
      String guide = guides.stretch(name + "_line", from, to, height);
      sections.add(
          "{ section = "
              + name
              + " follows = "
              + guide
              + " every = "
              + every
              + (thick == 1 ? "" : " long = " + thick)
              + " }");
      return;
    }
    for (Leg leg : legs) {
      var from = new Fraction(leg.first(), length);
      var to = new Fraction(leg.last(), length);
      String guide = guides.stretch(name + "_line", from, to, height);
      sections.add("{ section = " + name + " follows = " + guide + " }");
    }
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
    slots.put(name, "{ name = " + name + " follows = " + guide + " up = 1 }");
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

  /// The clear blocks over the deck that the type keeps: the usual four, or what the found one
  /// leaves where it has something of its own lower over the road.
  private int clear() {
    int clear = CLEAR;
    for (Cell cell : shape.reading().grid().all()) {
      int across = cell.at().o();
      int height = cell.at().dy();
      if (height > 0
          && height <= clear
          && across > deck.left()
          && across < deck.right()
          && !deck.section().containsKey(Spot.of(cell.at()))) {
        clear = height - 1;
      }
    }
    return clear;
  }
}
