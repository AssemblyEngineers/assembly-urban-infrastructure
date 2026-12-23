package urban_infrastructure.authoring;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;

/// What [TypeLayout] lays a type along. The type says what the structure is made like, and this
/// says where it is, what it is drawn with and what is around it.
///
/// ```java
/// var request =
///     new TypeRequest(
///         StructureLine.read(problem),
///         structure.kitOrDefault(StructureMembers.KIT),
///         Ground.level(62),
///         roles,
///         TypeDeck.section(new Name("roadway")));
/// ```
///
/// @param line the line and the stretch of it that the structure covers
/// @param kit the kit that has the type's roles, braces and sections
/// @param ground the ground under and beside the structure
/// @param roles the caller's role for each class of part
/// @param deck the deck the structure builds or carries
/// @param choices what the structure says for itself in place of its type
public record TypeRequest(
    StructureLine line, Kit kit, Ground ground, TypeRoles roles, TypeDeck deck, Choices choices) {
  /// Checks the parts.
  public TypeRequest {
    Objects.requireNonNull(line, "a layout needs a line");
    Objects.requireNonNull(kit, "a layout needs a kit");
    Objects.requireNonNull(ground, "a layout needs the ground");
    Objects.requireNonNull(roles, "a layout needs roles");
    Objects.requireNonNull(deck, "a layout needs a deck, which may be none");
    Objects.requireNonNull(choices, "a layout needs the structure's choices, which may be none");
  }

  /// A request of a structure that leaves everything to its type.
  public TypeRequest(StructureLine line, Kit kit, Ground ground, TypeRoles roles, TypeDeck deck) {
    this(line, kit, ground, roles, deck, Choices.none());
  }

  /// What a structure can say for itself. Each value that is present wins over the type's.
  ///
  /// @param span a bridge's own `span`, which replaces the `every` of its repeated supports
  /// @param top a wall's `top`, `crest` or `line`
  /// @param topUp a wall's `top_up`
  /// @param topHeight a wall's `top_height`
  /// @param returns a wall's `returns`
  /// @param lining a tunnel's `section`, the kit section that draws its lining
  public record Choices(
      OptionalLong span,
      Optional<String> top,
      OptionalLong topUp,
      OptionalLong topHeight,
      OptionalLong returns,
      Optional<Name> lining) {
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
