package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.space.Position;

/// The supports of a bridge type as [Supports] is asked about them, for any type, so that a caller
/// neither writes the rows itself nor has to know what a `Supports.Question` takes. [#question]
/// gives the whole question from what the caller has: the line, its stretch and the deck in the
/// request, the world and what is below.
///
/// ```java
/// var request =
///     new TypeRequest(line, problem::lower, kit, Ground.level(floor), roles, TypeDeck.carried(5, 1));
/// Supports.Question question = TypeSupports.of(type, request).question(problem, world, List.of());
/// if (Supports.place(question) instanceof Supports.Answer.Placed placed) {
///   Ground under = Supports.ground(question, placed);
///   // Lay the type over this ground, in a request that is the same but for it.
/// }
/// ```
///
/// The rows are those of the type as no support has moved. In a type whose guides change across
/// with the supports that hold them, the solve of a bridge places again once a support has moved,
/// and its answer can differ from the answer to these rows.
public final class TypeSupports {
  private final TypeRequest request;
  private final SupportRows asked;
  private final List<Supports.Row> rows;
  private final OptionalLong maxSpan;
  private final int startAbutment;
  private final int endAbutment;
  private final Map<Position, Long> lowest;
  private final Map<Position, Long> highest;

  private TypeSupports(TypeSpec spec, TypeRequest request, SupportRows asked) {
    this.request = request;
    this.asked = asked;
    this.rows = asked.rows();
    this.maxSpan = spec.maxSpan();
    this.startAbutment = spec.abutments().atStart() ? BridgeStructure.ABUTMENT : 0;
    this.endAbutment = spec.abutments().atEnd() ? BridgeStructure.ABUTMENT : 0;
    this.lowest = Collections.unmodifiableMap(new TreeMap<>(asked.lowest()));
    this.highest = Collections.unmodifiableMap(new TreeMap<>(asked.highest()));
  }

  /// Draws the deck of a request and reads the type's supports against it.
  ///
  /// @param type a bridge type
  /// @param request the line, the kit and the deck that the bridge builds or carries, as
  ///   `TypeLayout.lay` takes them. Its ground is not read
  /// @throws earthworks.authoring.Refusal when the deck cannot be drawn, as `TypeLayout` throws it
  /// @throws IllegalArgumentException for a type that is not a bridge type, or a request with no
  ///   deck
  public static TypeSupports of(StructureType type, TypeRequest request) {
    Objects.requireNonNull(type, "supports are those of a type");
    Objects.requireNonNull(request, "supports are measured from the deck of a request");
    if (type.kind() != StructureType.Kind.BRIDGE) {
      throw new IllegalArgumentException(
          "only a bridge type has supports that Supports places, and "
              + type.name().text()
              + " is not one");
    }
    return new TypeSupports(type.spec(), request, SupportRows.of(type, request));
  }

  /// The question of where the supports can stand under the stretch of the request's line, as the
  /// solve of a bridge asks it. It holds the stations and the columns at which the deck already
  /// lies on natural ground, so that a support that the ground takes is left out as the bridge
  /// leaves it out, and the clear heights that the site sets in `clear_over_road` and
  /// `clear_over_water` of `urban_infrastructure`. The boxes to keep off are the request's, or
  /// those that [KeepOut#read] gives for the solve's target when the request has none. The bridge
  /// is taken not to set `in_water`.
  ///
  /// About what is built under the deck, [Supports#place] can refuse where the bridge builds. The
  /// bridge's solve lets be what natural ground lies over, away from its supports and abutments,
  /// and a question does not carry that, so here any built block under the structure that `below`
  /// does not name stops it, unless `world` says that the site built it.
  ///
  /// @param problem the solve, which gives the site's settings, its protections and which blocks
  ///   are natural ground
  /// @param world the blocks around the stretch, as [SupportWorld#of] gives them. A cell that it
  ///   says the site built is no ground to lie on, as the cells that a host claims are none
  /// @param below the roadways, waters and built things that the bridge passes over, as its
  ///   `crosses` would name them
  /// @throws earthworks.authoring.Refusal when a clear height of the site is out of range
  public Supports.Question question(
      Problem problem, SupportWorld world, List<Supports.Below> below) {
    Objects.requireNonNull(problem, "a question is asked in a solve");
    Objects.requireNonNull(world, "a question needs the world");
    Objects.requireNonNull(below, "a question needs what is below, which may be nothing");
    StructureLine line = request.line();
    Supports.Walked walk = Supports.walked(line, request.lower(), request.roles());
    NaturalGround natural = NaturalGround.read(problem);
    Map<Position, Long> ungapped = asked.ungapped();
    Set<Position> resting =
        BridgeStructure.resting(
            ungapped,
            at -> BridgeStructure.soilOrRock(natural, world.block(at)) && !world.owned(at));
    return new Supports.Question(
        walk,
        line.first(),
        line.last(),
        rows,
        asked.deck(),
        maxSpan,
        request.choices().span(),
        startAbutment,
        endAbutment,
        lowest,
        highest,
        StructureSettings.clearanceFromAnywhere(problem, "clear_over_road"),
        StructureSettings.clearanceFromAnywhere(problem, "clear_over_water"),
        false,
        below,
        request.keepOut().orElseGet(() -> KeepOut.read(problem)),
        world,
        BridgeStructure.lying(line, asked, walk, ungapped, resting),
        resting);
  }

  /// One row for each record of the type's `supports`, in the type's order.
  public List<Supports.Row> rows() {
    return rows;
  }

  /// The deck as a question takes it: the offsets of its columns and the height of its surface at a
  /// station of the request's line.
  public Supports.Deck deck() {
    return asked.deck();
  }

  /// The type's `max_span`, or empty.
  public OptionalLong maxSpan() {
    return maxSpan;
  }

  /// How many stations long the abutment at the first station is, 0 where the type has none there.
  public int startAbutment() {
    return startAbutment;
  }

  /// How many stations long the abutment at the last station is, 0 where the type has none there.
  public int endAbutment() {
    return endAbutment;
  }

  /// The height of the lowest block of the deck, of what hangs from it or of the deck it carries,
  /// in each column under it, by the column at height 0. Supports, caps and abutments are not
  /// counted.
  public Map<Position, Long> lowest() {
    return lowest;
  }

  /// The height of the highest block of the structure, or of the deck it carries, in each column of
  /// [#lowest].
  public Map<Position, Long> highest() {
    return highest;
  }
}
