package urban_infrastructure.authoring;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// A bridge's deck: its own, drawn from a section of the kit, or its host's, which it reads.
final class DeckLayout {
  private final Frame frame;

  /// The height of the soffit from the line's: 0 for a deck one block thick.
  private long drop;

  private DeckLayout(Frame frame) {
    this.frame = frame;
  }

  /// Sets the outermost columns of the structure from the deck, and draws one of its own.
  static DeckLayout of(Frame frame) {
    var deck = new DeckLayout(frame);
    switch (frame.request.deck()) {
      case TypeDeck.Own own -> deck.own(own);
      case TypeDeck.Carried carried -> deck.carried(carried);
      case TypeDeck.Bare _ -> throw new IllegalArgumentException("a bridge has a deck");
    }
    return deck;
  }

  /// The blocks of a bridge's own deck as the structure's sweep lays them, joining cells and all.
  static List<Position> cells(Frame frame) {
    var cells = new LinkedHashSet<Position>();
    for (long across : frame.columns.offsets()) {
      for (int station = frame.first; station <= frame.last(); station++) {
        for (Columns.Span span : frame.columns.at(across, station)) {
          if (span.rank() != PartClasses.DECK) {
            continue;
          }
          for (long height = span.bottom(); height <= span.top(); height++) {
            cells.addAll(frame.blocks(across, station, height));
          }
        }
      }
    }
    return List.copyOf(cells);
  }

  /// The lowest cell of the deck at a line station, joining cells aside.
  long soffit(int station) {
    return frame.line(station) + drop;
  }

  private void own(TypeDeck.Own own) {
    List<Section> drawn = drawn(own);
    var shape = new Shape();
    for (Section section : drawn) {
      frame.left = Math.min(frame.left, section.across());
      frame.right = Math.max(frame.right, section.across());
      drop = Math.min(drop, section.up());
      for (int s = frame.first; s <= frame.last(); s++) {
        add(shape, section, s);
      }
    }
    shape.join();
    shape.claim(frame.columns, PartClasses.DECK, null, 0);
  }

  /// Splits a run at the surface, since what stands on the deck and what carries it are of other
  /// classes than the surface.
  private void add(Shape shape, Section section, int station) {
    long line = frame.line(station);
    BlockState state = section.part().content();
    long across = section.across();
    if (section.up() < 0) {
      Part under = frame.part(PartClasses.Kind.STRUCTURE, PartClasses.DECK, state);
      shape.add(across, station, line + section.up(), line + Math.min(section.toUp(), -1), under);
    }
    if (section.up() <= 0 && section.toUp() >= 0) {
      Part surface = frame.part(PartClasses.Kind.DECK_SURFACE, PartClasses.DECK, state);
      shape.add(across, station, line, line, surface);
    }
    if (section.toUp() > 0) {
      Part edge = frame.part(PartClasses.Kind.DECK_EDGE, PartClasses.DECK, state);
      shape.add(across, station, line + Math.max(section.up(), 1), line + section.toUp(), edge);
    }
  }

  private List<Section> drawn(TypeDeck.Own own) {
    var kit = frame.request.kit();
    String lack = "The kit " + kit.name().text() + " has no section " + own.section().text();
    if (!kit.hasSection(own.section())) {
      throw new Refusal(lack + ", which the deck is drawn from.", site());
    }
    try {
      return kit.section(
          own.section(),
          Side.EAST,
          0,
          1,
          (_, state) ->
              java.util.Optional.of(
                  frame.part(PartClasses.Kind.STRUCTURE, PartClasses.DECK, state)));
    } catch (LoweringRefusal refused) {
      throw new Refusal(
          "The section " + own.section().text() + " cannot be drawn: " + refused.getMessage() + ".",
          site());
    }
  }

  private org.assemblyengine.extension.api.space.Box site() {
    Position at = frame.request.line().stations().get(frame.first);
    return new org.assemblyengine.extension.api.space.Box(at, at);
  }

  private void carried(TypeDeck.Carried carried) {
    frame.right = carried.width() / 2;
    frame.left = -frame.right;
    drop = 1 - carried.deep();
    reserveHost(frame, carried);
  }

  /// Keeps the structure off the blocks of its host's deck: the band of the host's line, each
  /// column at the height of its nearest station.
  static void reserveHost(Frame frame, TypeDeck.Carried carried) {
    StructureLine line = frame.request.line();
    List<Position> stations = line.stations();
    Map<Position, Integer> firstStations = HostLine.firstStations(stations, 0, stations.size() - 1);
    for (Path.BandCell cell : line.line().cells(carried.width())) {
      Position at = cell.at();
      int nearest = HostLine.nearest(at, firstStations);
      long surface = stations.get(nearest).y();
      for (long deep = 0; deep < carried.deep(); deep++) {
        frame.reserved.add(new Position(at.x(), surface - deep, at.z()));
      }
    }
  }
}
