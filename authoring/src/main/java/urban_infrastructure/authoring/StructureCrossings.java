package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.HostSlots;
import urban_infrastructure.StructureMembers;

/// The elements that a structure passes over, which a member of its kind names.
final class StructureCrossings {
  private StructureCrossings() {}

  /// What a structure sees below it. Only the elements that it names can supply solved blocks.
  record Survey(List<Supports.Below> below, SnapshotWorld world) {}

  /// The peer query identifies a component's kind, even when the element carries a road. It
  /// gives the names. The digest read of crosses makes each named element's files available.
  static Survey survey(Problem problem, Member crosses, StructureLine line, SnapshotWorld world,
      Name builtKind, String advice) {
    var shown = new TreeMap<Position, BlockState>();
    var structures = new LinkedHashSet<Name>();
    if (problem.element().has(crosses.name())) {
      problem.peers(builtKind).forEach(peer -> structures.add(peer.name()));
    }
    List<Supports.Below> below =
        read(problem, crosses, line, advice, structures, shown);
    return new Survey(below, shown.isEmpty() ? world : new Reread.Shown(world, shown));
  }

  /// The roadway of each element that the member names.
  ///
  /// @param advice what the kind adds to the reason why an element cannot be crossed
  /// @throws Refusal when an element has no roadway to read
  static List<Supports.Below> read(
      Problem problem, Member crosses, StructureLine line, String advice) {
    return read(problem, crosses, line, advice, Set.of(), Map.of());
  }

  /// Read a roadway unless the element belongs to a kind whose solved blocks are read instead.
  private static List<Supports.Below> read(
      Problem problem,
      Member crosses,
      StructureLine line,
      String advice,
      Set<Name> structures,
      Map<Position, BlockState> shown) {
    Element structure = problem.element();
    Name member = crosses.name();
    var below = new ArrayList<Supports.Below>();
    int count = structure.has(member) ? structure.count(member) : 0;
    for (int i = 0; i < count; i++) {
      Name other = structure.element(member, i);
      if (structures.contains(other)) {
        var subject = new StopSubject(structure.name(), member, i);
        below.add(built(problem, other, line, subject, shown));
        continue;
      }
      try {
        HostLine road = HostLine.read(problem, other);
        below.add(new Supports.Below(other, Supports.Below.Kind.ROADWAY, road.roadway()));
      } catch (HostLine.Refusal unread) {
        var subject = new StopSubject(structure.name(), member, i);
        String reason =
            unread.getMessage()
                + " "
                + member.text()
                + " takes an element with line, radius and width, such as a road."
                + advice;
        throw new Refusal(reason, StructureBlocks.around(line.stations())).at(subject);
      }
    }
    return below;
  }

  /// Reads both what the solved structure sets and what it clears. The latter must read as air even
  /// before the excavation, when the snapshot still has rock there.
  private static Supports.Below built(
      Problem problem,
      Name name,
      StructureLine line,
      StopSubject subject,
      Map<Position, BlockState> shown) {
    Element element = problem.named(name);
    var blocks = new ArrayList<Position>();
    try {
      HostSlots file = HostSlots.read(element.dataFile(StructureMembers.SOLVED.name()));
      var forms = file.forms();
      if (forms.isEmpty() && file.cleared().isEmpty()) {
        return new Supports.Below(name, Supports.Below.Kind.BUILT, List.of());
      }
      if (problem.lower(forms) instanceof Lowered lowered) {
        var air = new BlockState("minecraft:air", Map.of());
        file.cleared().forEach(at -> shown.put(at, air));
        lowered
            .cells()
            .forEach((at, cell) -> {
              shown.put(at, cell.state());
              if (!SupportBlocks.AIR.contains(cell.state().block())) {
                blocks.add(at);
              }
            });
        blocks.sort(SupportJudge.FIRST);
        return new Supports.Below(name, Supports.Below.Kind.BUILT, blocks);
      }
    } catch (LoweringRefusal | IllegalArgumentException | IllegalStateException unreadable) {
      // A missing or unreadable file gives no answer for the ground below the structure.
    }
    throw new Refusal(
            "Cannot read the blocks of "
                + name.text()
                + ". Solve "
                + name.text()
                + " again.",
            StructureBlocks.around(line.stations()))
        .at(subject);
  }

  /// The blocks of those roadways under which the element's own formation asks for ground. A road
  /// asks where it stands on the ground, built or not, so a roadway over any other column has air
  /// under it, or belongs to an element that says nothing of the ground.
  static Set<Position> onGround(Problem problem, List<Supports.Below> roads) {
    var cells = new LinkedHashSet<Position>();
    for (Supports.Below road : roads) {
      Set<Position> columns = columnsAsked(problem.named(road.name()));
      road.cells().stream()
          .filter(cell -> columns.contains(new Position(cell.x(), 0, cell.z())))
          .forEach(cells::add);
    }
    return cells;
  }

  /// The columns that an element's saved formation has a row in, each at height 0, none where it
  /// has no formation that reads.
  private static Set<Position> columnsAsked(Element element) {
    var columns = new LinkedHashSet<Position>();
    try {
      Formation.decode(element.dataFile(StructureMembers.FORMATION.name()))
          .rows()
          .forEach(row -> columns.add(new Position(row.x(), 0, row.z())));
    } catch (IllegalArgumentException | IllegalStateException none) {
      return columns;
    }
    return columns;
  }
}
