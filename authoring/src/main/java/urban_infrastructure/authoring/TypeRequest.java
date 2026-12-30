package urban_infrastructure.authoring;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Function;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.Position;

/// What [TypeLayout] lays a type along. The type says what the structure is made like, and this
/// says where it is, what it is drawn with and what is around it.
///
/// ```java
/// var request =
///     new TypeRequest(
///         StructureLine.read(problem),
///         problem::lower,
///         structure.kitOrDefault(StructureMembers.KIT),
///         Ground.level(62),
///         roles,
///         TypeDeck.section(new Name("roadway")),
///         TypeRequest.Choices.none(),
///         Optional.of("urban_infrastructure:kits/plain_stone.aekit"));
/// ```
///
/// @param line the line and the stretch of it that the structure covers
/// @param lower the Engine's lowering, `problem::lower`, which the layout asks for the cell each
///   station has on the lines beside this one
/// @param kit the kit that has the type's roles, braces and sections
/// @param ground the ground under and beside the structure
/// @param roles the caller's role for each class of part
/// @param deck the deck the structure builds or carries
/// @param choices what the structure says for itself in place of its type
/// @param kitPath the kit's file as a design writes it, `library:path` for a library's, for the
///   stops that name it. A solver knows the path of its kind's default kit and passes it when the
///   structure leaves `kit` out. The Engine gives no component the path a design wrote, so it is
///   empty then
/// @param joints where another structure of the road begins or ends beside this one, which the
///   solver gives with [#beside]
/// @param keepOut the boxes the structure may not touch, when the solver gives them with [#keeping]
/// @param walls the full blocks of the bridges beside this one, which an end of a bridge leaves to
///   them, when the solver gives them with [#against]
public record TypeRequest(
    StructureLine line,
    Function<List<Form>, Lowering> lower,
    Kit kit,
    Ground ground,
    TypeRoles roles,
    TypeDeck deck,
    Choices choices,
    Optional<String> kitPath,
    Optional<KeepOut> keepOut,
    List<Joint> joints,
    Set<Position> walls) {
  /// Checks the parts.
  public TypeRequest {
    Objects.requireNonNull(line, "a layout needs a line");
    Objects.requireNonNull(lower, "a layout needs the Engine's lowering");
    Objects.requireNonNull(kit, "a layout needs a kit");
    Objects.requireNonNull(ground, "a layout needs the ground");
    Objects.requireNonNull(roles, "a layout needs roles");
    Objects.requireNonNull(deck, "a layout needs a deck, which may be none");
    Objects.requireNonNull(choices, "a layout needs the structure's choices, which may be none");
    Objects.requireNonNull(kitPath, "a layout needs the kit's path, which may be empty");
    Objects.requireNonNull(keepOut, "a layout needs the boxes to keep off, which may be empty");
    joints = List.copyOf(joints);
    walls = Collections.unmodifiableSet(walls);
  }

  /// A request that gives no boxes to keep off.
  public TypeRequest(
      StructureLine line,
      Function<List<Form>, Lowering> lower,
      Kit kit,
      Ground ground,
      TypeRoles roles,
      TypeDeck deck,
      Choices choices,
      Optional<String> kitPath) {
    this(
        line,
        lower,
        kit,
        ground,
        roles,
        deck,
        choices,
        kitPath,
        Optional.empty(),
        List.of(),
        Set.of());
  }

  /// This request for a structure that may not touch some boxes. Where the layout has a choice of
  /// blocks, as for one that joins a loose end, it takes none of theirs. The solver still asks
  /// [KeepOut#met] about everything the layout sets.
  public TypeRequest keeping(KeepOut boxes) {
    return new TypeRequest(
        line, lower, kit, ground, roles, deck, choices, kitPath, Optional.of(boxes), joints, walls);
  }

  /// This request for a structure that meets others of its road end to end. It shares the columns
  /// at each joint with the other, as [JoinedEnds] says.
  TypeRequest beside(List<Joint> met) {
    return new TypeRequest(
        line, lower, kit, ground, roles, deck, choices, kitPath, keepOut, met, walls);
  }

  /// This request for a bridge that stands beside others, whose full blocks its ends leave to them.
  TypeRequest against(Set<Position> theirs) {
    return new TypeRequest(
        line, lower, kit, ground, roles, deck, choices, kitPath, keepOut, joints, theirs);
  }

  /// The same request over the ground given by the placement of the supports.
  TypeRequest over(Ground placed) {
    return new TypeRequest(
        line, lower, kit, placed, roles, deck, choices, kitPath, keepOut, joints, walls);
  }

  /// This request with no gap, for the bridge that a gapped deck is held to.
  TypeRequest withoutGaps() {
    var without =
        new Choices(
            choices.span(),
            choices.top(),
            choices.topUp(),
            choices.topHeight(),
            choices.returns(),
            choices.lining(),
            choices.maxGrade(),
            choices.maxStep(),
            List.of());
    return new TypeRequest(
        line, lower, kit, ground, roles, deck, without, kitPath, keepOut, joints, walls);
  }

  /// This request along another line, such as the one [StructureLine#stepped] gives.
  TypeRequest along(StructureLine other) {
    return new TypeRequest(
        other, lower, kit, ground, roles, deck, choices, kitPath, keepOut, joints, walls);
  }

  /// A request whose kit a stop names by the member that names its file.
  public TypeRequest(
      StructureLine line,
      Function<List<Form>, Lowering> lower,
      Kit kit,
      Ground ground,
      TypeRoles roles,
      TypeDeck deck,
      Choices choices) {
    this(line, lower, kit, ground, roles, deck, choices, Optional.empty());
  }

  /// A request of a structure that leaves everything to its type.
  public TypeRequest(
      StructureLine line,
      Function<List<Form>, Lowering> lower,
      Kit kit,
      Ground ground,
      TypeRoles roles,
      TypeDeck deck) {
    this(line, lower, kit, ground, roles, deck, Choices.none());
  }

  /// A joint between this structure and another of its road, which begins at the station after this
  /// one's last or ends at the station before its first.
  ///
  /// @param from the first station of the earlier of the two
  /// @param low the last station before the joint
  /// @param to the last station of the later one
  /// @param lower whether this structure is the one before the joint
  /// @param tunnel whether the other is a tunnel
  /// @param bored whether this structure is one
  /// @param other the other, as a reason names it: its kind and its name
  public record Joint(
      int from, int low, int to, boolean lower, boolean tunnel, boolean bored, String other) {
    /// Whether one of the two is a tunnel and the other is not, so that the tunnel has an end here.
    boolean mouth() {
      return tunnel != bored;
    }

    /// The tunnel's station at this joint, where [#mouth] holds.
    int face() {
      return bored == lower ? low : low + 1;
    }
  }

  /// A stretch of stations of the line where a bridge builds no deck, both ends included.
  public record Gap(int from, int to) {
    /// Checks the order.
    ///
    /// @throws IllegalArgumentException when `from` is past `to`, which is a fault of the caller
    public Gap {
      if (from > to) {
        throw new IllegalArgumentException("a gap runs from " + from + " to " + to);
      }
    }
  }

  /// What a structure can say for itself. Each value that is present wins over the type's.
  ///
  /// @param span a bridge's own `span`, which replaces the `every` of its repeated supports
  /// @param top a wall's `top`, `crest` or `line`
  /// @param topUp a wall's `top_up`
  /// @param topHeight a wall's `top_height`
  /// @param returns a wall's `returns`
  /// @param lining a tunnel's `section`, the kit section that draws its lining
  /// @param maxGrade a bridge’s max_grade, the most a drawn leg may rise or fall per station
  /// @param maxStep a bridge's `max_step`, the largest step of its deck
  /// @param gaps a bridge's `gaps`
  public record Choices(
      OptionalLong span,
      Optional<String> top,
      OptionalLong topUp,
      OptionalLong topHeight,
      OptionalLong returns,
      Optional<Name> lining,
      Rational maxGrade,
      long maxStep,
      List<Gap> gaps) {
    /// Checks the values.
    ///
    /// @throws IllegalArgumentException when `span` is below 1, which is a fault of the caller
    public Choices {
      if (span.isPresent() && span.getAsLong() < 1) {
        throw new IllegalArgumentException(
            "span is " + span.getAsLong() + ", and it has to be at least 1");
      }
      if (maxGrade.numerator() < 0) {
        throw new IllegalArgumentException("max_grade must be zero or greater");
      }
      if (maxStep < 1) {
        throw new IllegalArgumentException(
            "max_step is " + maxStep + ", and it has to be at least 1");
      }
      gaps = List.copyOf(gaps);
    }

    /// A bridge with the default grade limit of 1 in 6.
    public Choices(
        OptionalLong span,
        Optional<String> top,
        OptionalLong topUp,
        OptionalLong topHeight,
        OptionalLong returns,
        Optional<Name> lining,
        long maxStep,
        List<Gap> gaps) {
      this(span, top, topUp, topHeight, returns, lining, new Rational(1, 6), maxStep, gaps);
    }

    /// The choices of a structure whose deck, if it has one, steps one block at most and has no
    /// gap.
    public Choices(
        OptionalLong span,
        Optional<String> top,
        OptionalLong topUp,
        OptionalLong topHeight,
        OptionalLong returns,
        Optional<Name> lining) {
      this(span, top, topUp, topHeight, returns, lining, 1, List.of());
    }

    /// Nothing of the structure's own.
    public static Choices none() {
      return new Choices(
          OptionalLong.empty(),
          Optional.empty(),
          OptionalLong.empty(),
          OptionalLong.empty(),
          OptionalLong.empty(),
          Optional.empty());
    }
  }
}
