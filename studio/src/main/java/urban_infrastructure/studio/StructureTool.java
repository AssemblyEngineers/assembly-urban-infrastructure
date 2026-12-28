package urban_infrastructure.studio;

import java.util.List;

/// The drawing tool of a kind of structure, which is an item of the toolbar.
///
/// @param id the id of the tool and of its action
/// @param title what the item and its palette entry say
/// @param description what the tool does
/// @param icon the name of one of Studio's icons
/// @param kind the element kind the tool places, which is also the name of its solver
/// @param workerTool the id of the component's authoring tool
record StructureTool(
    String id, String title, String description, String icon, String kind, String workerTool) {
  /// The module's one table of kinds. The module registers no item for a kind that is not here, so
  /// a change that publishes a kind of structure adds its row.
  static final List<StructureTool> ALL =
      List.of(
          new StructureTool(
              "bridge",
              "Bridge",
              "Draw the deck of a bridge point by point, or pick a road for it to carry. A saved"
                  + " bridge keeps the form it has.",
              "elevation",
              "bridge",
              "bridge"),
          new StructureTool(
              "wall",
              "Wall",
              "Draw the front of a wall's top point by point, with the ground it holds on the left,"
                  + " or pick a road for it to carry. A new wall's top follows the ground, not the"
                  + " heights of the points. With top = line a point is the top under the coping,"
                  + " and top_height counts from the points. A saved wall keeps its form.",
              "protection",
              "wall",
              "wall"),
          new StructureTool(
              "tunnel",
              "Tunnel",
              "Draw the floor of a tunnel point by point, or pick a road whose line it follows"
                  + " through the ground. A saved tunnel keeps the form it has.",
              "dimension",
              "tunnel",
              "tunnel"),
          new StructureTool(
              "conduit",
              "Conduit",
              "Draw the floor of a sewer, a service tunnel or a drain point by point, or pick a road"
                  + " whose line it follows. Conduits whose paths meet are joined. A saved conduit"
                  + " keeps the form it has.",
              "link",
              "conduit",
              "conduit"),
          new StructureTool(
              "fixtures",
              "Fixtures",
              "Draw a line for lamps and other parts, or pick a bridge or a road to put them on."
                  + " Saved fixtures keep the form they have.",
              "grid",
              "fixtures",
              "fixtures"),
          new StructureTool(
              "lock",
              "Lock",
              "Draw a lock with two points, from its upper gate on the upper water to its lower gate"
                  + " on the lower water.",
              "canal-lock",
              "lock",
              "lock"),
          new StructureTool(
              "culvert",
              "Culvert",
              "Draw a culvert point by point along the water that it lets through, from one side of"
                  + " the embankment to the other. The floor comes from the water, not the heights of"
                  + " the points. A saved culvert keeps its form.",
              "water",
              "culvert",
              "culvert"),
          new StructureTool(
              "weir",
              "Weir",
              "Draw a weir with two points, where its crest starts and in the lower water, or"
                  + " across a dam for its spillway.",
              "weir",
              "weir",
              "weir"));
}
