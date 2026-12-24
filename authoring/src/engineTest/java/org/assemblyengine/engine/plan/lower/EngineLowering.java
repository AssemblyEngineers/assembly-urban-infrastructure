package org.assemblyengine.engine.plan.lower;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.LoweredSlot;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.SlotPoint;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.assemblyengine.sync.protocol.Registry;

/// The lowering of the pinned Engine, as `Problem.lower` of a solve gives it, without a world. The
/// resolver is not exported, so this stands in its package.
public final class EngineLowering {
  private static final Registry REGISTRY =
      new Registry(
          "1.20.1",
          Map.of("minecraft", "1.20.1"),
          Map.of(
              "minecraft:stone",
              new Registry.Family(
                  "minecraft",
                  new Registry.States(Map.of(), Map.of()),
                  new Registry.Traits(false, List.of(), List.of(), List.of(), false, false))),
          Map.of());

  private EngineLowering() {}

  /// The cells and slot points of some forms within bounds, or why the Engine refuses them. It
  /// knows no block but stone, so it turns none.
  public static Lowering lower(Box bounds, List<Form> forms) {
    return lower(bounds, forms, REGISTRY);
  }

  /// As [#lower(Box, List)], with the registry of a site, which says how its blocks turn.
  public static Lowering lower(Box bounds, List<Form> forms, Registry registry) {
    Formed formed =
        new FormResolver(FormContext.withoutWorld(bounds, registry))
            .formed(forms, Collections.emptySortedMap(), _ -> Optional.empty(), _ -> true);
    if (!formed.causes().isEmpty()) {
      return new LoweringRefused(formed.causes().stream().map(Object::toString).toList());
    }
    if (formed.outside()) {
      return new LoweringRefused(List.of("outside_bounds"));
    }
    var cells = new LinkedHashMap<Position, LoweredCell>();
    formed
        .cells()
        .forEach((at, written) ->
            cells.put(at, new LoweredCell(written.part().orElseThrow().content(), written.part())));
    var slots = new LinkedHashMap<Name, LoweredSlot>();
    formed
        .slots()
        .forEach((name, slot) ->
            slots.put(
                new Name(name),
                new LoweredSlot(
                    slot.outside(),
                    slot.points().stream()
                        .map(point -> new SlotPoint(point.at(), side(point.turns())))
                        .toList())));
    return new Lowered(cells, slots);
  }

  private static Side side(int turns) {
    return switch (turns) {
      case 0 -> Side.EAST;
      case 1 -> Side.SOUTH;
      case 2 -> Side.WEST;
      default -> Side.NORTH;
    };
  }
}
