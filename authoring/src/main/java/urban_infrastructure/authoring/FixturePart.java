package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import urban_infrastructure.Fixtures;
import urban_infrastructure.StructureRoles;

/// A part of the kit that the element places, turned to face each way it is asked for. The Engine's
/// lowering turns its blocks.
final class FixturePart {
  private final Problem problem;
  private final Name name;
  private final Map<Position, Part> cells;
  private final Map<Side, Map<Position, Part>> turned = new EnumMap<>(Side.class);

  private FixturePart(Problem problem, Name name, Map<Position, Part> cells) {
    this.problem = problem;
    this.name = name;
    this.cells = cells;
  }

  /// @param name the element's part, or one that stands in for it
  /// @throws Refusal when the kit has no part of the name
  static FixturePart read(Problem problem, Kit kit, Name name) {
    Element element = problem.element();
    if (!kit.hasPart(name)) {
      throw new Refusal(
              "The kit "
                  + kit.name().text()
                  + " has no part "
                  + name.text()
                  + ", which "
                  + element.name().text()
                  + " places."
                  + (kit.parts().isEmpty()
                      ? ""
                      : " Its parts are "
                          + String.join(", ", kit.parts().stream().map(Name::text).toList())
                          + "."),
              problem.bounds())
          .at(new StopSubject(element.name(), Fixtures.PART.name()));
    }
    Map<Position, Part> cells =
        kit.part(
            name,
            (_, state) -> Optional.of(Part.of(StructureRoles.FIXTURE, Fixtures.PART_TAG, state)));
    return new FixturePart(problem, name, cells);
  }

  Name name() {
    return name;
  }

  /// The sides the part reaches to, seen along its forward.
  FixtureFacing.Reach reach() {
    return FixtureFacing.reach(cells.keySet());
  }

  /// The part's blocks by where they lie from its origin when its forward is a side.
  ///
  /// @throws Refusal when the Engine cannot turn the part so
  Map<Position, Part> facing(Side forward) {
    Map<Position, Part> offsets = turned.get(forward);
    if (offsets == null) {
      // A part without blocks has nothing to turn.
      offsets = cells.isEmpty() ? cells : turn(forward);
      turned.put(forward, offsets);
    }
    return offsets;
  }

  /// Stamped in the middle of the site, where a part has the most room.
  private Map<Position, Part> turn(Side forward) {
    Box site = problem.bounds();
    var origin =
        new Position(
            Math.floorDiv(site.min().x() + site.max().x(), 2),
            Math.floorDiv(site.min().y() + site.max().y(), 2),
            Math.floorDiv(site.min().z() + site.max().z(), 2));
    var stamp = new Form.Stamp(new Anchor.At(origin), Kit.turns(forward), cells);
    var lowering = problem.lower(List.of(stamp));
    if (lowering instanceof LoweringRefused refused) {
      Element element = problem.element();
      throw new Refusal(
              "The part of "
                  + element.name().text()
                  + " cannot be planned: "
                  + String.join(", ", refused.causes())
                  + ".",
              site)
          .at(new StopSubject(element.name(), Fixtures.PART.name()));
    }
    var offsets = new LinkedHashMap<Position, Part>();
    ((Lowered) lowering)
        .cells()
        .forEach((at, cell) ->
            offsets.put(
                new Position(at.x() - origin.x(), at.y() - origin.y(), at.z() - origin.z()),
                cell.part().orElseThrow()));
    return offsets;
  }
}
