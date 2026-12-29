package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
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
import urban_infrastructure.StructureRoles;

/// The elements that a structure passes over or stands beside, which members of its kind name.
final class StructureCrossings {
  private StructureCrossings() {}

  /// What a structure sees below it. Only the elements that it names can supply solved blocks.
  ///
  /// @param below one for each element that it names, in that order
  /// @param written the blocks of those with a roadway that stand off it
  /// @param world the world with all their blocks in it
  record Survey(List<Supports.Below> below, List<Supports.Below> written, SnapshotWorld world) {}

  /// What a structure sees of those beside it, from their solved files alone.
  ///
  /// @param blocks every cell that each writes
  /// @param shown what the solve reads at those cells, whether or not the others are built
  /// @param walls the cells that one of them fills with a full block
  record Beside(
      List<Supports.Below> blocks, Map<Position, BlockState> shown, Set<Position> walls) {}

  /// The blocks of the elements that the member names, each of which has to be of the kind. A name
  /// that is missing or that leads back here never gets this far: the Engine stops at it.
  ///
  /// The shown blocks are the ground that an element gives back, its water, and air for the rest,
  /// so that nothing it built bears, is felled or is cleared.
  ///
  /// @throws Refusal at a name of another kind, or an element whose solved file does not read
  static Beside beside(Problem problem, Member member, StructureLine line, Name kind) {
    Element structure = problem.element();
    var blocks = new ArrayList<Supports.Below>();
    var shown = new TreeMap<Position, BlockState>();
    var walls = new TreeSet<Position>(SupportJudge.FIRST);
    if (!structure.has(member.name())) {
      return new Beside(blocks, shown, walls);
    }
    Set<Name> peers = new LinkedHashSet<>();
    problem.peers(kind).forEach(peer -> peers.add(peer.name()));
    for (int i = 0; i < structure.count(member.name()); i++) {
      Name other = structure.element(member.name(), i);
      var subject = new StopSubject(structure.name(), member.name(), i);
      if (!peers.contains(other)) {
        String reason =
            "The "
                + kind.text()
                + " "
                + structure.name().text()
                + " names "
                + other.text()
                + " in "
                + member.name().text()
                + ", which is not a "
                + kind.text()
                + ". Name a "
                + kind.text()
                + " there, or take "
                + other.text()
                + " out of "
                + member.name().text()
                + ".";
        throw new Refusal(reason, StructureBlocks.around(line.stations())).at(subject);
      }
      var theirs = new TreeMap<Position, BlockState>();
      var cells = new TreeSet<Position>(SupportJudge.FIRST);
      Written written = readable(problem, other, line, subject);
      var air = new BlockState("minecraft:air", Map.of());
      written.cleared().forEach(at -> theirs.put(at, air));
      written
          .cells()
          .forEach((at, cell) -> {
            boolean ground =
                cell.part().filter(part -> part.role().equals(StructureRoles.GROUND)).isPresent();
            theirs.put(at, ground ? cell.state() : holdsWater(cell.state()) ? water() : air);
            // What it gives back where it stood before is none of its blocks, and leaves
            // its solved file once that is built.
            if (!ground) {
              cells.add(at);
              if (WallSealBlocks.full(cell.state())) {
                walls.add(at);
              }
            }
          });
      blocks.add(new Supports.Below(other, Supports.Below.Kind.BESIDE, List.copyOf(cells)));
      shown.putAll(theirs);
    }
    return new Beside(blocks, shown, walls);
  }

  private static boolean holdsWater(BlockState state) {
    return SupportBlocks.WATER.contains(state.block())
        || state.property("waterlogged", "false").equals("true");
  }

  private static BlockState water() {
    return new BlockState("minecraft:water", Map.of());
  }

  /// The peer query identifies a component's kind, even when the element carries a road. It gives
  /// the names. The digest read of crosses makes each named element's files available.
  static Survey survey(
      Problem problem,
      Member crosses,
      StructureLine line,
      SnapshotWorld world,
      Name builtKind,
      String advice) {
    var shown = new TreeMap<Position, BlockState>();
    var structures = new LinkedHashSet<Name>();
    if (problem.element().has(crosses.name())) {
      problem.peers(builtKind).forEach(peer -> structures.add(peer.name()));
    }
    List<Supports.Below> below = read(problem, crosses, line, advice, structures, shown);
    var written = new ArrayList<Supports.Below>();
    for (Supports.Below road : below) {
      if (road.kind() == Supports.Below.Kind.ROADWAY) {
        blocks(problem, road.name())
            .ifPresent(found -> {
              shown.putAll(found.shown());
              offSurface(road, found.built()).ifPresent(written::add);
            });
      }
    }
    return new Survey(below, written, shown.isEmpty() ? world : new Reread.Shown(world, shown));
  }

  /// Those of an element's blocks that are no part of its roadway, such as a wall on its edge. The
  /// roadway keeps its clear height; these are only the cells they take.
  private static Optional<Supports.Below> offSurface(Supports.Below road, List<Position> built) {
    Set<Position> surface = new LinkedHashSet<>(road.cells());
    List<Position> others = built.stream().filter(at -> !surface.contains(at)).toList();
    return others.isEmpty()
        ? Optional.empty()
        : Optional.of(new Supports.Below(road.name(), Supports.Below.Kind.BLOCKS, others));
  }

  /// What an element's solved file says of its blocks.
  ///
  /// @param shown what a solve reads at each cell that the element writes or clears, built or not
  /// @param built the cells that will hold a block that is neither air, water nor natural ground,
  ///   in order of x, then z, then y
  record Blocks(Map<Position, BlockState> shown, List<Position> built) {}

  /// Reads the blocks of an element that the caller has in `crosses`, so that the caller can keep
  /// clear of them before they are built as it does afterwards. The caller reads the world through
  /// the shown blocks, and takes the built ones as the element's own. Empty where the element keeps
  /// no solved file of the shared format that reads; the caller then knows its roadway alone.
  static Optional<Blocks> blocks(Problem problem, Name element) {
    return written(problem, element)
        .map(written -> {
          var natural = SupportWorld.naturalBlocks(NaturalGround.read(problem));
          var shown = new TreeMap<Position, BlockState>();
          var built = new ArrayList<Position>();
          var air = new BlockState("minecraft:air", Map.of());
          written.cleared().forEach(at -> shown.put(at, air));
          written
              .cells()
              .forEach((at, cell) -> {
                shown.put(at, cell.state());
                String block = cell.state().block();
                if (!SupportBlocks.AIR.contains(block)
                    && !SupportBlocks.WATER.contains(block)
                    && !natural.test(block)) {
                  built.add(at);
                }
              });
          built.sort(SupportJudge.FIRST);
          return new Blocks(shown, built);
        });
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
    Written written = readable(problem, name, line, subject);
    var air = new BlockState("minecraft:air", Map.of());
    var blocks = new ArrayList<Position>();
    written.cleared().forEach(at -> shown.put(at, air));
    written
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

  /// The cells that an element's solved file writes.
  private record Written(List<Position> cleared, Map<Position, LoweredCell> cells) {}

  /// The same of an element that cannot be left unread.
  private static Written readable(
      Problem problem, Name name, StructureLine line, StopSubject subject) {
    return written(problem, name)
        .orElseThrow(() ->
            new Refusal(
                    "Cannot read the blocks of "
                        + name.text()
                        + ". Solve "
                        + name.text()
                        + " again.",
                    StructureBlocks.around(line.stations()))
                .at(subject));
  }

  /// Empty where the file does not read.
  private static Optional<Written> written(Problem problem, Name name) {
    Element element = problem.named(name);
    try {
      HostSlots file = HostSlots.read(element.dataFile(StructureMembers.SOLVED.name()));
      var forms = file.forms();
      if (forms.isEmpty() && file.cleared().isEmpty()) {
        return Optional.of(new Written(List.of(), Map.of()));
      }
      if (problem.lower(forms) instanceof Lowered lowered) {
        return Optional.of(new Written(file.cleared(), lowered.cells()));
      }
    } catch (LoweringRefusal | IllegalArgumentException | IllegalStateException unreadable) {
      // A missing or unreadable file gives no answer for what the element writes.
    }
    return Optional.empty();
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
