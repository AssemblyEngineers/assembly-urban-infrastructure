package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;

/// The blocks that a conduit's lining is built of. Which cells it takes comes from the layers of
/// its type, as its [ConduitShape] has them. A section of the kit supplies blocks for those cells.
final class ConduitParts {
  private final Frame frame;
  private final TypeSpec.Tunnel tunnel;

  /// The part of each block of a section's sweep, empty where the lining is that of the layers.
  private final Map<Position, Part> drawn;

  private ConduitParts(Frame frame, Map<Position, Part> drawn) {
    this.frame = frame;
    this.tunnel = frame.spec.requiredTunnel();
    this.drawn = drawn;
  }

  /// The parts of a conduit's lining.
  ///
  /// @throws Refusal when the kit lacks a name, or a section does not fill the cells of the layers
  static ConduitParts of(Problem problem, ConduitDesign design, Kit kit, Optional<String> kitPath) {
    var request =
        new TypeRequest(
            design.line(),
            problem::lower,
            kit,
            Ground.level(problem.bounds().min().y()),
            new TypeRoles(
                StructureRoles.BODY,
                StructureRoles.SURFACE,
                StructureRoles.EDGE,
                StructureRoles.FIXTURE),
            TypeDeck.none(),
            new TypeRequest.Choices(
                java.util.OptionalLong.empty(),
                Optional.empty(),
                java.util.OptionalLong.empty(),
                java.util.OptionalLong.empty(),
                java.util.OptionalLong.empty(),
                Optional.empty()),
            kitPath);
    var frame = new Frame(design.type().type().spec(), request);
    Optional<Chosen> section = section(design);
    if (section.isEmpty()) {
      return new ConduitParts(frame, Map.of());
    }
    return new ConduitParts(frame, drawn(problem, design, frame, section.get(), kit));
  }

  /// The section that draws a conduit, with the element and the member that name it.
  private record Chosen(Name section, Name element) {}

  private static Optional<Chosen> section(ConduitDesign design) {
    Name member = StructureMembers.SECTION.name();
    if (design.element().has(member)) {
      return Optional.of(new Chosen(design.element().name(member), design.name()));
    }
    if (design.element().has(urban_infrastructure.Tunnel.CLEAR_WIDTH.name())) {
      return Optional.empty();
    }
    return design.type().section().map(name -> new Chosen(name, design.typeName()));
  }

  private static Map<Position, Part> drawn(
      Problem problem, ConduitDesign design, Frame frame, Chosen chosen, Kit kit) {
    frame.requireSection(chosen.section(), "section", -1, "section");
    StructureLine line = design.line();
    Set<ConduitShape.Cross> layers = ConduitShape.liningCross(design.size()).keySet();
    var columns = new Columns();
    for (int station = line.first(); station <= line.last(); station++) {
      List<Section> grid =
          frame.drawn(chosen.section(), station, PartClasses.LINING, "section", -1, "section");
      if (station == line.first()) {
        requireCells(design, chosen, grid, layers, kit);
      }
      for (Section cell : grid) {
        long height = frame.line(station);
        columns.claim(
            cell.across(),
            station,
            Math.toIntExact(height + cell.up()),
            Math.toIntExact(height + cell.toUp()),
            cell.part(),
            PartClasses.LINING,
            null);
      }
    }
    return ConduitShape.lowered(line, design.size(), problem::lower, columns);
  }

  private static void requireCells(
      ConduitDesign design,
      Chosen chosen,
      List<Section> grid,
      Set<ConduitShape.Cross> layers,
      Kit kit) {
    var filled = new LinkedHashSet<ConduitShape.Cross>();
    for (Section cell : grid) {
      for (long up = cell.up(); up <= cell.toUp(); up++) {
        filled.add(new ConduitShape.Cross(cell.across(), up));
      }
    }
    var over = filled.stream().filter(cell -> !layers.contains(cell)).findFirst();
    var under = layers.stream().filter(cell -> !filled.contains(cell)).findFirst();
    if (over.isEmpty() && under.isEmpty()) {
      return;
    }
    ConduitShape.Cross cell = over.orElseGet(under::orElseThrow);
    String where =
        "the column "
            + Math.abs(cell.across())
            + (cell.across() < 0
                ? " to the left of"
                : cell.across() > 0 ? " to the right of" : " on")
            + " the path, in the row "
            + Math.abs(cell.up())
            + (cell.up() < 0 ? " under" : " over")
            + " the floor";
    String reason =
        "The section "
            + chosen.section().text()
            + " does not fit the conduit "
            + design.name().text()
            + ": it "
            + (over.isPresent() ? "fills " : "leaves empty ")
            + where
            + ", where the layers of "
            + design.typeName().text()
            + " and its clear space of "
            + design.size().width()
            + " by "
            + design.size().height()
            + " have "
            + (over.isPresent() ? "no lining." : "lining.")
            + (ConduitType.older(kit)
                ? " The kit "
                    + kit.name().text()
                    + " is older than the conduit kind, since it has no part shaft_cover: its section "
                    + chosen.section().text()
                    + " was drawn before a conduit took it. Copy that section from a shipped kit of"
                    + " this version, or give the conduit clear_width, which takes the blocks of the"
                    + " layers."
                : "");
    throw new Refusal(reason, StructureBlocks.around(design.line().stations()))
        .at(new StopSubject(chosen.element(), StructureMembers.SECTION.name()));
  }

  /// The part of a block of the lining.
  Part lining(Position at, ConduitShape.Lining cell) {
    Part part = drawn.get(at);
    if (part != null) {
      return part;
    }
    if (cell.rank() == PartClasses.RIB) {
      return frame.structural(tunnel.rib().orElseThrow(), PartClasses.RIB, "rib", -1, "rib");
    }
    int layer =
        cell.rank() == ConduitShape.Lining.CLOSING
            ? innermost(cell.side())
            : PartClasses.LINING - cell.rank();
    return frame.structural(
        tunnel.lining().get(layer).part(), PartClasses.LINING - layer, "lining", layer, "part");
  }

  /// The part of the walls of a shaft, that of the innermost layer of the walls.
  Part wall() {
    int layer = innermost(TypeSpec.Sides.WALLS);
    return frame.structural(
        tunnel.lining().get(layer).part(), PartClasses.LINING - layer, "lining", layer, "part");
  }

  /// The place in the lining of the innermost layer that covers a side.
  private int innermost(TypeSpec.Sides side) {
    int i = 0;
    while (tunnel.lining().get(i).where() != TypeSpec.Sides.ALL
        && tunnel.lining().get(i).where() != side) {
      i++;
    }
    return i;
  }
}
