package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;

/// What a conduit reads of its `tunnel_type`, as `docs/types.md` says under "Conduit types".
///
/// @param type the type as a tunnel's is read
/// @param section the section of the kit that gives the blocks of the lining, where the type names
///   one
/// @param shaftSize the width of the clear space of a shaft
/// @param cover the part of the kit that closes a shaft
/// @param ladder the part of the kit that a shaft holds, where the type names one
record ConduitType(
    StructureType type, Optional<Name> section, long shaftSize, Name cover, Optional<Name> ladder) {
  private static final Name SECTION = new Name("section");
  private static final Name SHAFT_SIZE = new Name("shaft_size");
  private static final Name SHAFT_COVER = new Name("shaft_cover");
  private static final Name LADDER = new Name("ladder");

  /// The part that closes a shaft where the type names none.
  private static final Name DEFAULT_COVER = new Name("shaft_cover");

  private static final long WIDEST_SHAFT = 5;

  /// Whether a kit was made before there were conduits: it has no cover for a shaft under the name
  /// that the types take.
  static boolean older(Kit kit) {
    return !kit.hasPart(DEFAULT_COVER);
  }

  /// Reads a type element.
  ///
  /// @throws Refusal when it is not a `tunnel_type`, a value in it is one that a conduit does not
  ///   take, or it asks for something that a conduit does not build
  static ConduitType read(Problem problem, Element element, Name name) {
    StructureType type = StructureType.of(problem, element, name, StructureType.Kind.TUNNEL);
    TypeSpec spec = type.spec();
    TypeFields fields = TypeFields.of(problem.bounds(), name, element);
    requireNone(problem, name, "guides", spec.guides().size());
    requireNone(problem, name, "points", fields.count("points"));
    requireNone(problem, name, "sections", spec.sections().size());
    requireNone(problem, name, "braces", spec.braces().size());
    requireNone(problem, name, "slots", spec.slots().size());
    return new ConduitType(
        type,
        fields.name(SECTION.text()),
        fields.integer(SHAFT_SIZE.text(), 1, 1, WIDEST_SHAFT),
        fields.name(SHAFT_COVER.text()).orElse(DEFAULT_COVER),
        fields.name(LADDER.text()));
  }

  private static void requireNone(Problem problem, Name type, String member, int records) {
    if (records > 0) {
      String reason =
          "The type "
              + type.text()
              + " has "
              + member
              + ", which a conduit does not build, so the conduit would not match it. Use a type"
              + " without "
              + member
              + ".";
      throw new Refusal(reason, problem.bounds()).at(new StopSubject(type, new Name(member)));
    }
  }

  TypeSpec.Tunnel tunnel() {
    return type.spec().requiredTunnel();
  }

  /// The size of a conduit of this type.
  ///
  /// @param width the conduit's own `clear_width`
  /// @return empty when neither the conduit nor the type gives a width
  Optional<ConduitShape.Size> size(OptionalLong width) {
    TypeSpec.Tunnel tunnel = tunnel();
    OptionalLong chosen = width.isPresent() ? width : tunnel.clearWidth();
    if (chosen.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        new ConduitShape.Size(
            chosen.getAsLong(),
            tunnel.clearHeight(),
            tunnel.lining(),
            tunnel.rib().isPresent() ? tunnel.ribEvery() : 0,
            tunnel.ribLong()));
  }

  /// The value of a whole-number member of a conduit, where it writes one.
  static OptionalLong written(Element conduit, Member member) {
    return conduit.has(member.name())
        ? OptionalLong.of(conduit.integer(member.name()))
        : OptionalLong.empty();
  }
}
