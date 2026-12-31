package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureForms;
import urban_infrastructure.StructureMembers;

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

  /// The request's line with its steps placed for the deck of its own that the request draws. A gap
  /// takes blocks away and moves no step, so the deck is drawn whole.
  static StructureLine stepped(TypeSpec spec, TypeRequest request) {
    TypeRequest whole = request.withoutGaps();
    var frame = new Frame(spec, whole);
    of(frame);
    return request
        .line()
        .stepped(
            frame.left,
            frame.right,
            request.choices().maxStep(),
            frame.walk,
            line -> surface(spec, whole.along(line)));
  }

  /// The walked surface of a bridge's own deck along the request's line, as the Engine lays the
  /// deck by itself. What a section draws above its surface can take the place of the surface where
  /// the line steps, so the surface's heights are read from a lowering.
  ///
  /// @throws IllegalArgumentException when the Engine cannot lay the deck
  private static List<Position> surface(TypeSpec spec, TypeRequest request) {
    var frame = new Frame(spec, request);
    of(frame);
    Form.Sweep sweep = Emitter.sweep(frame, frame.columns, List.of(), List.of());
    if (request.lower().apply(StructureForms.forms(sweep, List.of())) instanceof Lowered lowered) {
      return TypeLayout.surface(lowered, TypeLayout.ownDeckTags());
    }
    throw new IllegalArgumentException("the deck cannot be laid");
  }

  /// The cells of the deck of its own that the request draws, by itself, with one role drawn in the
  /// block of its step role.
  static Columns painted(TypeSpec spec, TypeRequest request, Name atStep) {
    var frame = new Frame(spec, request);
    frame.atStep = atStep;
    of(frame);
    return frame.columns;
  }

  /// The lowest cell of the deck at a line station, joining cells aside.
  long soffit(int station) {
    return frame.line(station) + drop;
  }

  private void own(TypeDeck.Own own) {
    if (!frame.request.kit().hasSection(own.section())) {
      throw new Refusal(
          "The "
              + frame.kit()
              + " has no section "
              + own.section().text()
              + ", which the deck is drawn from.",
          site());
    }
    var shape = new Shape();
    for (int s = frame.first; s <= frame.last(); s++) {
      for (Section section : drawn(own, s)) {
        frame.left = Math.min(frame.left, section.across());
        frame.right = Math.max(frame.right, section.across());
        drop = Math.min(drop, section.up());
        add(shape, section, s);
      }
    }
    drop -= Underside.deep(frame);
    join(shape);
    // A gap has the deck's width and depth about it, and none of its blocks. The deck is drawn as
    // without one, and a cell whose blocks are all in a gap goes here. One with some of its blocks
    // in a gap stays until the layout is done, and then DeckGaps cuts it.
    if (!frame.request.choices().gaps().isEmpty()) {
      frame.wholeDeck = new Columns();
      shape.claim(frame.wholeDeck, PartClasses.DECK, null, 0);
      shape.keep((across, station) ->
          frame.walk.stretch(across, station).stream().anyMatch(at -> !frame.gapped(at)));
    }
    shape.claim(frame.columns, PartClasses.DECK, null, 0);
  }

  private void join(Shape shape) {
    if (frame.spec.underside().isEmpty()) {
      shape.join();
      return;
    }
    shape.joinThicker(
        Underside.deep(frame),
        Underside.part(frame),
        (across, station, top, bottom) -> Underside.overRock(frame, across, station, top, bottom));
  }

  /// Splits a run at the surface, since what stands on the deck and what carries it are of other
  /// classes than the surface.
  private void add(Shape shape, Section section, int station) {
    long line = frame.line(station);
    BlockState state = section.part().content();
    long across = section.across();
    // An offset that cannot be laid past a bend is left to the lowering, whose stop names the deck.
    if (frame.walk.fitsAt(across)) {
      frame.walk.stretch(across, station).stream()
          .filter(at -> !frame.gapped(at))
          .forEach(at -> floor(at, line + section.up() - Underside.deep(frame)));
    }
    if (section.up() < 0) {
      Part under = frame.part(PartClasses.Kind.STRUCTURE, PartClasses.DECK, state);
      shape.add(across, station, line + section.up(), line + Math.min(section.toUp(), -1), under);
    }
    if (section.up() <= 0 && section.toUp() >= 0) {
      frame.surfaced.add(across);
      Part surface = frame.part(PartClasses.Kind.DECK_SURFACE, PartClasses.DECK, state);
      shape.add(across, station, line, line, surface);
    }
    if (section.toUp() > 0) {
      Part edge = frame.part(PartClasses.Kind.DECK_EDGE, PartClasses.DECK, state);
      shape.add(across, station, line + Math.max(section.up(), 1), line + section.toUp(), edge);
    }
  }

  /// The deck's section at a station. A block of it that cannot be turned stops there, at the kit
  /// that has the block.
  private List<Section> drawn(TypeDeck.Own own, int station) {
    try {
      return frame.built(own.section(), station, PartClasses.DECK);
    } catch (LoweringRefusal refused) {
      Position at = frame.request.line().stations().get(station);
      var subject = kitSubject(frame.request.line());
      throw new Refusal(
              "The section "
                  + own.section().text()
                  + " of the "
                  + frame.kit()
                  + " cannot be drawn: "
                  + refused.getMessage()
                  + ".",
              new org.assemblyengine.extension.api.space.Box(at, at))
          .at(subject);
    }
  }

  /// Where a stop about the deck's section is shown: at the structure's `kit`. The Engine fails a
  /// solve whose stop names a member that the element does not have, so a line that is not a
  /// structure's, such as a host's, is shown at the member that gives it.
  static StopSubject kitSubject(StructureLine line) {
    return line.ofStructure()
        ? new StopSubject(line.source().element(), StructureMembers.KIT.name())
        : line.source();
  }

  private org.assemblyengine.extension.api.space.Box site() {
    Position at = frame.request.line().stations().get(frame.first);
    return new org.assemblyengine.extension.api.space.Box(at, at);
  }

  private void carried(TypeDeck.Carried carried) {
    frame.right = carried.width() / 2;
    frame.left = -frame.right;
    drop = 1 - carried.deep() - Underside.deep(frame);
    reserveHost(frame, carried);
    frame.hostDeck.forEach(at -> floor(at, at.y() - frame.base));
    if (frame.spec.underside().isPresent()) {
      Underside.carried(frame, carried.width(), carried.deep());
    }
  }

  private void floor(Position at, long height) {
    frame.deckFloors.merge(new Position(at.x(), 0, at.z()), height, Math::min);
  }

  /// Keeps the structure off the blocks of its host's deck: the band of the host's line, each
  /// column at the height of its nearest station.
  static void reserveHost(Frame frame, TypeDeck.Carried carried) {
    StructureLine line = frame.request.line();
    List<Position> stations = line.stations();
    Map<Position, Integer> firstStations = HostLine.firstStations(stations, 0, stations.size() - 1);
    for (Path.BandCell cell : band(frame, line, carried.width())) {
      Position at = cell.at();
      int nearest = HostLine.nearest(at, firstStations);
      long surface = stations.get(nearest).y();
      frame.hostColumns.merge(new Position(at.x(), 0, at.z()), surface - frame.base, Math::min);
      for (long deep = 0; deep < carried.deep(); deep++) {
        frame.hostDeck.add(new Position(at.x(), surface - deep, at.z()));
      }
    }
    // A column that the line passes over twice keeps the deck at both heights.
    var laid = LaidLine.of(line.corners(), line.radii()).at(stations);
    for (Position at : HostLine.crossings(laid, carried.width())) {
      for (long deep = 0; deep < carried.deep(); deep++) {
        frame.hostDeck.add(new Position(at.x(), at.y() - deep, at.z()));
      }
    }
    frame.reserved.addAll(frame.hostDeck);
  }

  static List<Path.BandCell> band(Frame frame, StructureLine line, long width) {
    try {
      return line.line().cells(width);
    } catch (IllegalArgumentException unfit) {
      long half = width / 2;
      throw Walk.unlayable(frame.walk.fitsAt(-half) ? half : -half, line.corners());
    }
  }
}
