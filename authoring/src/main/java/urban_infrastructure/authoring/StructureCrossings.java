package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.HostSlots;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Tunnel;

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

  /// What a structure sees of the elements in `crosses`, with what each solve of theirs writes.
  static Survey survey(
      Problem problem, Member crosses, StructureLine line, SnapshotWorld world, String advice) {
    var shown = new TreeMap<Position, BlockState>();
    List<Supports.Below> below =
        read(problem, crosses, line, advice, name -> structure(problem, name), shown);
    var written = new ArrayList<Supports.Below>();
    for (Supports.Below road : below) {
      if (road.kind() == Supports.Below.Kind.ROADWAY) {
        blocks(problem, road.name(), road.kind())
            .ifPresent(found -> {
              shown.putAll(found.shown());
              if (!found.built().isEmpty()) {
                written.add(
                    new Supports.Below(road.name(), Supports.Below.Kind.BLOCKS, found.built()));
              }
            });
      }
    }
    return new Survey(below, written, shown.isEmpty() ? world : new Reread.Shown(world, shown));
  }

  /// What an element's solved file says of its blocks.
  ///
  /// @param shown what a solve reads at each cell that the element writes or clears, built or not
  /// @param built the cells that a structure crossing the element keeps clear of, in order of x,
  ///   then z, then y: every cell that a structure fills, and of any other element those off its
  ///   roadway that hold neither air, water nor ground
  record Blocks(Map<Position, BlockState> shown, List<Position> built) {}

  /// Reads the blocks of an element that the caller has in `crosses`. The solve of a structure that
  /// crosses it reads them here, so a caller that reads the world through the shown blocks and
  /// keeps clear of the built ones finds before the element is built what that solve finds
  /// afterwards. Empty where the element keeps no solved file of the shared format that reads; the
  /// caller then knows its roadway alone.
  ///
  /// The element must be one that the solving element names, because a peer has no files to read.
  ///
  /// @param kind how the caller crosses the element, as its `Supports.Below` says: `ROADWAY` for
  ///   one with a roadway, whose surface, water and ground are not built, or `BUILT` for a
  ///   structure, every block of which is. The caller says it because a solve may ask the Engine
  ///   only for the kinds of its own component.
  /// @throws IllegalArgumentException for any other kind
  static Optional<Blocks> blocks(Problem problem, Name element, Supports.Below.Kind kind) {
    boolean structure =
        switch (kind) {
          case ROADWAY -> false;
          case BUILT -> true;
          case BESIDE, BLOCKS, WATER ->
              throw new IllegalArgumentException(
                  "An element is crossed as ROADWAY or BUILT, not as " + kind + ".");
        };
    Set<Position> surface = structure ? Set.of() : surface(problem, element);
    return written(problem, element)
        .map(written -> {
          var shown = new TreeMap<Position, BlockState>();
          var built = new ArrayList<Position>();
          var air = new BlockState("minecraft:air", Map.of());
          written.cleared().forEach(at -> shown.put(at, air));
          written
              .cells()
              .forEach((at, cell) -> {
                shown.put(at, cell.state());
                boolean empty = SupportBlocks.AIR.contains(cell.state().block());
                boolean passed =
                    !structure
                        && (SupportBlocks.WATER.contains(cell.state().block())
                            || ground(cell)
                            || surface.contains(at));
                if (!empty && !passed) {
                  built.add(at);
                }
              });
          built.sort(SupportJudge.FIRST);
          return new Blocks(shown, built);
        });
  }

  /// Whether a crossing takes every block of the element as built: a tunnel's, whose water and
  /// ground are its lining. The peer query identifies a component's kind, even when the element
  /// carries a road.
  private static boolean structure(Problem problem, Name element) {
    return problem.peers(Tunnel.KIND).stream().anyMatch(peer -> peer.name().equals(element));
  }

  /// The world with what the elements of the member write beside the surfaces of their roadways in
  /// it, built or not. A structure reads its ground from this, so that it finds before they are
  /// built what it finds afterwards. An element with nothing beside its surface changes nothing.
  static SnapshotWorld standing(Problem problem, Member crosses, SnapshotWorld before) {
    return beside(problem, crosses, before, state -> !SupportBlocks.AIR.contains(state.block()));
  }

  /// The same of their water alone. A culvert reads any other block that they built as what stood
  /// there before, and water as it is.
  static SnapshotWorld water(Problem problem, Member crosses, SnapshotWorld before) {
    return beside(problem, crosses, before, state -> SupportBlocks.WATER.contains(state.block()));
  }

  private static SnapshotWorld beside(
      Problem problem, Member crosses, SnapshotWorld before, Predicate<BlockState> taken) {
    var beside = new LinkedHashMap<Position, BlockState>();
    for (Name other : named(problem, crosses)) {
      Set<Position> surface = surface(problem, other);
      blocks(problem, other, Supports.Below.Kind.ROADWAY)
          .ifPresent(found ->
              found
                  .shown()
                  .forEach((at, state) -> {
                    if (!surface.contains(at) && taken.test(state)) {
                      beside.put(at, state);
                    }
                  }));
    }
    return beside.isEmpty() ? before : new Reread.Shown(before, beside);
  }

  /// What a shaft comes up among.
  ///
  /// @param world the world as it is once the elements are built
  /// @param theirs whose each block is that one of them has beside its roadway or as its surface,
  ///   and that is not ground
  record Crossed(SnapshotWorld world, Map<Position, Name> theirs) {}

  static Crossed crossed(Problem problem, Member crosses, SnapshotWorld before) {
    var shown = new LinkedHashMap<Position, BlockState>();
    var theirs = new LinkedHashMap<Position, Name>();
    for (Name other : named(problem, crosses)) {
      Set<Position> surface = surface(problem, other);
      blocks(problem, other, Supports.Below.Kind.ROADWAY)
          .ifPresent(found -> {
            shown.putAll(found.shown());
            found.built().forEach(at -> theirs.put(at, other));
            found
                .shown()
                .forEach((at, state) -> {
                  if (surface.contains(at) && !SupportBlocks.AIR.contains(state.block())
                      || SupportBlocks.WATER.contains(state.block())) {
                    theirs.put(at, other);
                  }
                });
          });
    }
    return new Crossed(new Reread.Shown(before, shown), theirs);
  }

  private static List<Name> named(Problem problem, Member member) {
    Element structure = problem.element();
    int count = structure.has(member.name()) ? structure.count(member.name()) : 0;
    return IntStream.range(0, count).mapToObj(i -> structure.element(member.name(), i)).toList();
  }

  /// The surface cells of an element's roadway, none where it has no roadway to read. The roadway
  /// keeps its clear height by itself.
  private static Set<Position> surface(Problem problem, Name element) {
    try {
      return new LinkedHashSet<>(HostLine.read(problem, element).roadway());
    } catch (HostLine.Refusal none) {
      return Set.of();
    }
  }

  /// Ground is what a part of the class of the earth is made of, whatever its block.
  private static boolean ground(LoweredCell cell) {
    return cell.part().filter(part -> part.role().spatialClass() == SpatialClass.EARTH).isPresent();
  }

  /// The roadway of each element that the member names.
  ///
  /// @param advice what the kind adds to the reason why an element cannot be crossed
  /// @throws Refusal when an element has no roadway to read
  static List<Supports.Below> read(
      Problem problem, Member crosses, StructureLine line, String advice) {
    return read(problem, crosses, line, advice, _ -> false, Map.of());
  }

  /// Read a roadway unless the element is a structure, whose solved blocks are read instead.
  private static List<Supports.Below> read(
      Problem problem,
      Member crosses,
      StructureLine line,
      String advice,
      Predicate<Name> structures,
      Map<Position, BlockState> shown) {
    Element structure = problem.element();
    Name member = crosses.name();
    var below = new ArrayList<Supports.Below>();
    int count = structure.has(member) ? structure.count(member) : 0;
    for (int i = 0; i < count; i++) {
      Name other = structure.element(member, i);
      if (structures.test(other)) {
        var subject = new StopSubject(structure.name(), member, i);
        Blocks found =
            blocks(problem, other, Supports.Below.Kind.BUILT)
                .orElseThrow(() -> unreadable(other, line, subject));
        shown.putAll(found.shown());
        below.add(new Supports.Below(other, Supports.Below.Kind.BUILT, found.built()));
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

  /// The cells that an element's solved file writes.
  private record Written(List<Position> cleared, Map<Position, LoweredCell> cells) {}

  /// The same of an element that cannot be left unread.
  private static Written readable(
      Problem problem, Name name, StructureLine line, StopSubject subject) {
    return written(problem, name).orElseThrow(() -> unreadable(name, line, subject));
  }

  private static Refusal unreadable(Name name, StructureLine line, StopSubject subject) {
    return new Refusal(
            "Cannot read the blocks of " + name.text() + ". Solve " + name.text() + " again.",
            StructureBlocks.around(line.stations()))
        .at(subject);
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
