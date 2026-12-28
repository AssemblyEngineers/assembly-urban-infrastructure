package urban_infrastructure.authoring;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import urban_infrastructure.Fixtures;

/// What stands at each place: the element's part, facing the way the place does, or the part of its
/// `else` chain that the roadway there allows, turned as [FixtureFacing] says.
final class FixtureParts {
  private final List<FixturePart> chain;
  private final List<FixtureFacing.Reach> reaches;

  /// The roadway that the parts face, none where they face the way the line runs.
  private final Optional<FixtureFacing.Roadway> roadway;

  /// A slot that defaults to facing the road keeps its own facing where neither side has one.
  private final boolean defaultRoad;

  private FixtureParts(
      List<FixturePart> chain, Optional<FixtureFacing.Roadway> roadway, boolean defaultRoad) {
    this.chain = chain;
    this.defaultRoad = defaultRoad;
    this.reaches = chain.stream().map(FixturePart::reach).toList();
    this.roadway = roadway;
  }

  /// A part by its name and its blocks by where they lie from the origin.
  record Stand(String part, Map<Position, Part> cells) {}

  /// @throws earthworks.authoring.Refusal when the kit has no part of the element's name, or
  ///   road_within is out of its range
  static FixtureParts read(Problem problem, Kit kit, FixtureSpots spots) {
    Element element = problem.element();
    // The kit can only answer about the else of a part it has.
    Name wanted = element.name(Fixtures.PART.name());
    FixturePart first = FixturePart.read(problem, kit, wanted);
    if (!spots.facesRoad(element)) {
      return new FixtureParts(List.of(first), Optional.empty(), false);
    }

    List<FixturePart> chain =
        FixtureFacing.chain(wanted, name -> otherwise(kit, name)).stream()
            .map(name -> name.equals(wanted) ? first : FixturePart.read(problem, kit, name))
            .toList();
    var roadway = new FixtureFacing.Roadway(spots.roadway(), within(problem));
    return new FixtureParts(chain, Optional.of(roadway), !element.has(Fixtures.FACES.name()));
  }

  /// A slot's new default turns arms. Parts without one keep their old clearance, including where a
  /// host names a lane through a place. An explicit road choice checks every part.
  Set<Position> clearance(FixtureSpots spots) {
    if (defaultRoad && reaches.getFirst() == FixtureFacing.Reach.NEITHER) {
      return Set.of();
    }
    return spots.roadway();
  }

  boolean defaultRoad() {
    return defaultRoad;
  }

  boolean facesRoad() {
    return roadway.isPresent();
  }

  /// How far from a place a roadway may be to count.
  private static int within(Problem problem) {
    Element element = problem.element();
    Name member = Fixtures.ROAD_WITHIN.name();
    long within = element.has(member) ? element.integer(member) : Fixtures.DEFAULT_ROAD_WITHIN;
    if (within < 1 || within > Fixtures.MAX_ROAD_WITHIN) {
      throw FixtureSpots.refusal(
          problem,
          member,
          "needs a road_within from 1 to " + Fixtures.MAX_ROAD_WITHIN + ", not " + within + ".");
    }
    return (int) within;
  }

  private static Optional<Name> otherwise(Kit kit, Name part) {
    return kit.hasElse(part) ? Optional.of(kit.elsePart(part)) : Optional.empty();
  }

  /// The name of the element's part, which a place that gets none is saved under.
  String named() {
    return chain.getFirst().name().text();
  }

  /// What stands at a place, or nothing where the roadway there allows no part of the chain.
  ///
  /// @throws earthworks.authoring.Refusal when the Engine cannot turn the part
  Optional<Stand> at(FixtureSpots.Spot spot) {
    if (roadway.isEmpty()) {
      return Optional.of(stand(chain.getFirst(), spot.facing()));
    }
    FixtureFacing.Sides sides =
        roadway.get().beside(spot.at(), spot.facing(), spot.across(), spot.onRoad());
    if (defaultRoad
        && sides.left() == FixtureFacing.Sides.NONE
        && sides.right() == FixtureFacing.Sides.NONE) {
      return Optional.of(stand(chain.getFirst(), spot.facing()));
    }
    return FixtureFacing.choose(reaches, sides, spot.facing())
        .map(choice -> stand(chain.get(choice.part()), choice.forward()));
  }

  private static Stand stand(FixturePart part, Side forward) {
    return new Stand(part.name().text(), part.facing(forward));
  }
}
