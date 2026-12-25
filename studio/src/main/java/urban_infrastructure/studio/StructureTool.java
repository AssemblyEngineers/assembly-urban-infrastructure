package urban_infrastructure.studio;

import java.util.List;
import java.util.Optional;

/// One drawing tool of a kind of structure, which is an item of the toolbar.
///
/// @param id the id of the tool and of its action
/// @param title what the item and its palette entry say
/// @param description what the tool does
/// @param icon the name of one of Studio's icons
/// @param kind the element kind the tool places, which is also the name of its solver
/// @param workerTool the id of the component's authoring tool
/// @param line the member that places a structure drawn with this tool, `path` or `carries`
record StructureTool(
    String id,
    String title,
    String description,
    String icon,
    String kind,
    String workerTool,
    String line) {
  /// The module's one table of kinds. A kind has a row for each way a tool places it, and the
  /// module registers no item for a kind that is not here. A change that publishes a kind of
  /// structure adds its rows.
  ///
  /// The bridge has two because Studio gives a tool that takes drawn points no way to pick an
  /// element or set stations.
  static final List<StructureTool> ALL =
      List.of(
          new StructureTool(
              "bridge",
              "Bridge",
              "Place the deck of a bridge point by point, each at the height of the deck there.",
              "elevation",
              "bridge",
              "bridge",
              "path"),
          new StructureTool(
              "bridge-on-road",
              "Bridge on a road",
              "Pick a road for a bridge to carry, then the first and last station it spans.",
              "link",
              "bridge",
              "bridge_on_road",
              "carries"));

  /// Why this tool cannot take the selected structure: it is of this kind, and it is placed the way
  /// another row of the kind draws it. Empty when the tool can take it, or starts a new one.
  Optional<String> refusal(SelectedStructure selected) {
    if (!selected.kind().equals(kind) || selected.members().containsKey(line)) {
      return Optional.empty();
    }
    return ALL.stream()
        .filter(other -> other.kind().equals(kind) && selected.members().containsKey(other.line()))
        .findFirst()
        .map(other ->
            selected.name()
                + (other.line().equals("carries")
                    ? " carries " + selected.members().get("carries")
                    : " has a path of its own")
                + ". Use "
                + other.title()
                + ", or clear the selection to start a new "
                + kind
                + ".");
  }
}
