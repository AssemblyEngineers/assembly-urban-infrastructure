package urban_infrastructure.authoring;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;

/// The supports of a bridge type as [Supports] is asked about them: what a `Supports.Question`
/// takes from the type and from the deck, for any type, so that a caller does not write the rows
/// itself. What it takes from the site is the caller's: the clear heights, what is below, the world
/// and where the deck lies on the ground.
///
/// ```java
/// var request =
///     new TypeRequest(line, problem::lower, kit, Ground.level(floor), roles, TypeDeck.carried(5, 1))
///         .keeping(KeepOut.read(problem));
/// TypeSupports asked = TypeSupports.of(type, request);
/// var question =
///     new Supports.Question(
///         Supports.walked(line, problem::lower, roles),
///         line.first(),
///         line.last(),
///         asked.rows(),
///         asked.maxSpan(),
///         request.choices().span(),
///         asked.startAbutment(),
///         asked.endAbutment(),
///         asked.lowest(),
///         asked.highest(),
///         clearOverRoad,
///         clearOverWater,
///         false,
///         List.of(),
///         KeepOut.read(problem),
///         world);
/// ```
///
/// The answer goes back into the layout with [Supports#ground], in a request that is the same but
/// for that ground.
///
/// The rows are those of the type as no support has moved. In a type whose guides change across
/// with the supports that hold them, the solve of a bridge places again once a support has moved,
/// and its answer can differ from the answer to these rows.
public final class TypeSupports {
  private final List<Supports.Row> rows;
  private final OptionalLong maxSpan;
  private final int startAbutment;
  private final int endAbutment;
  private final Map<Position, Long> lowest;
  private final Map<Position, Long> highest;

  private TypeSupports(TypeSpec spec, SupportRows asked) {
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
    return new TypeSupports(type.spec(), SupportRows.of(type, request));
  }

  /// One row for each record of the type's `supports`, in the type's order.
  public List<Supports.Row> rows() {
    return rows;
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
