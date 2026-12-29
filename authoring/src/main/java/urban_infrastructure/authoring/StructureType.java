package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.StructureMembers;

/// A `bridge_type`, `wall_type` or `tunnel_type` element, read and checked as `docs/types.md` in
/// the repository says. [TypeLayout] lays it out.
///
/// A solver reads the type its structure names, or the default:
///
/// ```java
/// Name name = problem.element().elementOrDefault(StructureMembers.TYPE);
/// StructureType type = StructureType.read(problem, name, StructureType.Kind.BRIDGE);
/// ```
public final class StructureType {
  /// The three kinds of type.
  public enum Kind {
    /// A `bridge_type`.
    BRIDGE,
    /// A `wall_type`.
    WALL,
    /// A `tunnel_type`.
    TUNNEL
  }

  private final TypeSpec spec;

  private StructureType(TypeSpec spec) {
    this.spec = spec;
  }

  /// A type that was read some other way than from an element.
  static StructureType of(TypeSpec spec) {
    return new StructureType(spec);
  }

  /// Reads the type of a name.
  ///
  /// @param problem the solve
  /// @param name the type element's name
  /// @param kind the kind that the caller's structure takes
  /// @throws Refusal when the element is not a type of that kind, or a value or a name in it is one
  ///   the contract does not allow. For an element of the wrong kind it names the member
  ///   [StructureMembers#TYPE] of the solved element, where that member names the type. A caller
  ///   that took the name from another member adds that one with `Refusal.at`, which leaves an
  ///   address that is already given
  public static StructureType read(Problem problem, Name name, Kind kind) {
    return new StructureType(TypeReader.read(problem, name, kind));
  }

  /// [#read] of a type element that the caller found.
  static StructureType of(Problem problem, Element element, Name name, Kind kind) {
    return new StructureType(TypeReader.read(problem, element, name, kind));
  }

  /// The type element's name.
  public Name name() {
    return spec.name();
  }

  /// The kind it was read as.
  public Kind kind() {
    return spec.kind();
  }

  /// For a wall type: whether the wall holds ground at its back, `faces = back`.
  public boolean facesBack() {
    return spec.wall() != null && spec.wall().facesBack();
  }

  /// For a wall type: whether the wall holds water, `holds = water`.
  public boolean holdsWater() {
    return spec.wall() != null && spec.wall().holdsWater();
  }

  /// For a tunnel type: `bored`, `covered` or `either`.
  public String method() {
    return spec.tunnel() == null ? "" : spec.tunnel().method();
  }

  /// For a tunnel type: the least ground over the roof, 0 for another kind.
  public long minCover() {
    return spec.tunnel() == null ? 0 : spec.tunnel().minCover();
  }

  /// This tunnel type as a tunnel lays it: with its own `clear_width` where it writes one.
  StructureType forTunnel(OptionalLong clearWidth) {
    return new StructureType(spec.withTunnel(spec.requiredTunnel().wide(clearWidth)));
  }

  /// This tunnel type without its portals, for what is asked of the bore alone.
  StructureType flush() {
    return new StructureType(spec.withTunnel(spec.requiredTunnel().flush()));
  }

  TypeSpec spec() {
    return spec;
  }
}
