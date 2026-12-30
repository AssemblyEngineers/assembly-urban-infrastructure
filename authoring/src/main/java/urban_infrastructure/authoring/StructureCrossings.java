package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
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
      blocks.add(beside(other, readable(problem, other, line, subject), shown, walls));
    }
    return new Beside(blocks, shown, walls);
  }

  /// A failed read still identifies the neighbor, even when the file gives no cells.
  record NeighborStop(Name name, String reason, Box box) {}

  /// The question's crossings and the world they show, or the first neighbor that could not be
  /// read.
  record TrialCrossings(
      List<Supports.Below> below,
      Map<Position, BlockState> shown,
      Set<Position> walls,
      Optional<NeighborStop> stop,
      Optional<Name> missing) {}

  /// Read the named crossings before adding the host's return. A return is part of the proposed
  /// deck's own line, so it must not read an earlier solution of that host as a crossing.
  static TrialCrossings trialCrossings(
      Problem problem,
      StructureLine line,
      List<Supports.Below> below,
      Set<Name> given,
      TypeRoles caller,
      List<Supports.Below> returns,
      Map<Name, TypeSupports.Supply> supplies,
      Optional<Name> source) {
    var missing =
        source.or(() ->
            below.stream()
                .map(Supports.Below::name)
                .filter(name -> !supplies.containsKey(name) && !TypeSupports.named(problem, name))
                .findFirst());
    if (missing.isPresent()) {
      return new TrialCrossings(below, Map.of(), Set.of(), Optional.empty(), missing);
    }
    var roles =
        new ArrayList<>(List.of(caller.body(), caller.surface(), caller.edge(), caller.fixture()));
    caller.overlay().ifPresent(roles::add);
    var crossed = new TreeMap<Position, BlockState>();
    var walls = new TreeSet<Position>(SupportJudge.FIRST);
    var ordered = new ArrayList<Supports.Below>();
    var edges = new ArrayList<Supports.Below>();
    Name reading = line.source().element();
    try {
      for (var crossing : below) {
        reading = crossing.name();
        if (crossing.kind() == Supports.Below.Kind.BESIDE) continue;
        if (crossing.kind() == Supports.Below.Kind.WATER) {
          ordered.add(crossing);
          var supply = supplies.get(reading);
          if (supply != null) addEdges(crossing, suppliedBlocks(crossing, supply), crossed, edges);
          continue;
        }
        if (crossing.kind() == Supports.Below.Kind.BUILT) {
          var found =
              trialBlocks(problem, crossing, roles, supplies)
                  .orElseThrow(() -> unreadable(crossing.name(), line));
          crossed.putAll(found.shown());
          ordered.add(new Supports.Below(reading, crossing.kind(), found.built()));
        } else if (crossing.kind() == Supports.Below.Kind.ROADWAY) {
          ordered.add(crossing);
        } else {
          throw new Refusal(
              "Give the roadway of " + reading.text() + " without its edge blocks.",
              StructureBlocks.around(line.stations()));
        }
      }
      for (var road : ordered) {
        if (road.kind() != Supports.Below.Kind.ROADWAY) continue;
        reading = road.name();
        var found =
            trialBlocks(problem, road, roles, supplies)
                .orElseThrow(() -> unreadable(road.name(), line));
        addEdges(road, found, crossed, edges);
      }
      ordered.addAll(returns);
      var shown = new TreeMap<Position, BlockState>();
      for (var neighbor : below) {
        if (neighbor.kind() != Supports.Below.Kind.BESIDE) continue;
        reading = neighbor.name();
        ordered.add(trialNeighbor(problem, line, neighbor, given, roles, shown, walls, supplies));
      }
      ordered.addAll(edges);
      // The full solve gives way to neighbors before surveying crossings, even when a neighbor
      // returns ground that a crossing clears. The question still lists crossings first.
      shown.putAll(crossed);
      return new TrialCrossings(ordered, shown, walls, Optional.empty(), Optional.empty());
    } catch (LoweringRefusal failure) {
      return failed(
          below,
          reading,
          Objects.requireNonNull(failure.getMessage()),
          StructureBlocks.around(line.stations()));
    } catch (Refusal failure) {
      var stop = failure.stopped().stops().getFirst();
      return failed(below, reading, stop.reason(), stop.box());
    }
  }

  /// Contradictory facts are a caller error even if another element cannot be read.
  static void validateSupplies(
      List<Supports.Below> below, Map<Name, TypeSupports.Supply> supplies) {
    for (var entry : below) {
      var name = entry.name();
      var supply = supplies.get(name);
      if (supply == null) continue;
      var taken = new TreeSet<>(supply.taken());
      taken.addAll(entry.cells());
      for (var at : supply.ground()) {
        var state = supply.shown().get(at);
        if (state == null || SupportBlocks.AIR.contains(state.block())) {
          throw new IllegalArgumentException(
              name.text()
                  + " gives back ground at "
                  + StructureBlocks.told(at)
                  + " without a block.");
        }
        if (supply.taken().contains(at)
            || entry.kind() == Supports.Below.Kind.BESIDE && taken.contains(at)) {
          throw new IllegalArgumentException(
              name.text() + " takes " + StructureBlocks.told(at) + " but gives it back as ground.");
        }
      }
      for (var at : taken) {
        var state = supply.shown().get(at);
        if (state != null && SupportBlocks.AIR.contains(state.block())) {
          throw new IllegalArgumentException(
              name.text() + " takes " + StructureBlocks.told(at) + " but gives it as air.");
        }
      }
    }
  }

  /// Keep the off-surface cells distinct. A leg allowed in water still cannot pass through a solid
  /// wall beside or beneath the surface.
  private static void addEdges(
      Supports.Below crossing,
      Blocks found,
      Map<Position, BlockState> shown,
      List<Supports.Below> edges) {
    shown.putAll(found.shown());
    if (!found.built().isEmpty()) {
      edges.add(new Supports.Below(crossing.name(), Supports.Below.Kind.BLOCKS, found.built()));
    }
  }

  /// A supplied element bypasses the named lookup even when the caller names it.
  private static Optional<Blocks> trialBlocks(
      Problem problem,
      Supports.Below crossing,
      List<Role> roles,
      Map<Name, TypeSupports.Supply> supplies)
      throws LoweringRefusal {
    var supply = supplies.get(crossing.name());
    if (supply == null) return blocks(problem, crossing.name(), crossing.kind(), roles);
    return Optional.of(suppliedBlocks(crossing, supply));
  }

  /// A solid shown by the design is a block even without a separate claim. A road's own clearance
  /// covers its surface. A leg allowed in water still has to clear a solid there.
  private static Blocks suppliedBlocks(Supports.Below crossing, TypeSupports.Supply supply) {
    var built = new TreeSet<Position>(SupportJudge.FIRST);
    built.addAll(supply.taken());
    supply
        .shown()
        .forEach((at, state) -> {
          boolean structure = crossing.kind() == Supports.Below.Kind.BUILT;
          if (structure
              ? !SupportBlocks.AIR.contains(state.block())
              : solid(state) && !supply.ground().contains(at)) {
            built.add(at);
          }
        });
    if (crossing.kind() == Supports.Below.Kind.BUILT) {
      built.addAll(crossing.cells());
    } else if (crossing.kind() == Supports.Below.Kind.ROADWAY) {
      built.removeAll(crossing.cells());
    } else {
      crossing
          .cells()
          .forEach(at -> {
            var state = supply.shown().get(at);
            if (state != null && SupportBlocks.WATER.contains(state.block())) built.remove(at);
          });
    }
    return new Blocks(supply.shown(), List.copyOf(built));
  }

  /// A waterlogged block still occupies its cell.
  private static boolean solid(BlockState state) {
    return !SupportBlocks.AIR.contains(state.block())
        && !SupportBlocks.WATER.contains(state.block());
  }

  /// A missing file cannot stand for an empty footprint. The order of the saved cells is the one
  /// the solver checks, even when the caller supplied the same cells in another order.
  private static Supports.Below trialNeighbor(
      Problem problem,
      StructureLine line,
      Supports.Below neighbor,
      Set<Name> given,
      List<Role> roles,
      Map<Position, BlockState> shown,
      Set<Position> walls,
      Map<Name, TypeSupports.Supply> supplies)
      throws LoweringRefusal {
    Name name = neighbor.name();
    if (!given.contains(name)) {
      throw new Refusal(
          "The caller did not include " + name.text() + " in the names for beside.",
          StructureBlocks.around(line.stations()));
    }
    var supply = supplies.get(name);
    if (supply != null) return suppliedNeighbor(neighbor, supply, shown, walls);
    var written = written(problem, name, roles).orElseThrow(() -> unreadable(name, line));
    var actual = beside(name, written, shown, walls);
    if (!new HashSet<>(actual.cells()).equals(new HashSet<>(neighbor.cells()))) {
      throw new Refusal(
          "The blocks of " + name.text() + " in beside differ from its solved file. Read it again.",
          StructureBlocks.around(line.stations()));
    }
    return actual;
  }

  /// A neighbor's known solids can hold a shared wall. Unknown cells still bar a support, but do
  /// not give it bearing. Show water and returned ground as the full solve does.
  private static Supports.Below suppliedNeighbor(
      Supports.Below neighbor,
      TypeSupports.Supply supply,
      Map<Position, BlockState> shown,
      Set<Position> walls) {
    var taken = new TreeSet<Position>(SupportJudge.FIRST);
    taken.addAll(neighbor.cells());
    taken.addAll(supply.taken());
    var air = new BlockState("minecraft:air", Map.of());
    supply
        .shown()
        .forEach((at, state) -> {
          if (taken.contains(at) || solid(state) && !supply.ground().contains(at)) {
            taken.add(at);
            shown.put(at, holdsWater(state) ? water() : air);
            if (WallSealBlocks.full(state)) walls.add(at);
          } else {
            shown.put(at, state);
          }
        });
    return new Supports.Below(neighbor.name(), neighbor.kind(), List.copyOf(taken));
  }

  private static Refusal unreadable(Name name, StructureLine line) {
    return new Refusal(
        "Cannot read the blocks of " + name.text() + ". Solve " + name.text() + " again.",
        StructureBlocks.around(line.stations()));
  }

  private static TrialCrossings failed(
      List<Supports.Below> below, Name name, String reason, Box box) {
    return new TrialCrossings(
        below,
        Map.of(),
        Set.of(),
        Optional.of(new NeighborStop(name, reason, box)),
        Optional.empty());
  }

  /// Read the cells the neighbor keeps and what it gives back, in both a trial and a full solve.
  private static Supports.Below beside(
      Name other, Written written, Map<Position, BlockState> shown, Set<Position> walls) {
    var cells = new TreeSet<Position>(SupportJudge.FIRST);
    var air = new BlockState("minecraft:air", Map.of());
    written.cleared().forEach(at -> shown.put(at, air));
    written
        .cells()
        .forEach((at, cell) -> {
          boolean ground = ground(cell);
          shown.put(at, ground ? cell.state() : holdsWater(cell.state()) ? water() : air);
          // What it gives back where it stood before is none of its blocks, and leaves
          // its solved file once that is built.
          if (!ground) {
            cells.add(at);
            if (WallSealBlocks.full(cell.state())) {
              walls.add(at);
            }
          }
        });
    return new Supports.Below(other, Supports.Below.Kind.BESIDE, List.copyOf(cells));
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

  /// The cells that what a structure crosses built, by what the structure reads below itself.
  static Set<Position> built(List<Supports.Below> below) {
    return below.stream()
        .filter(crossing ->
            crossing.kind() == Supports.Below.Kind.BLOCKS
                || crossing.kind() == Supports.Below.Kind.BUILT)
        .flatMap(crossing -> crossing.cells().stream())
        .collect(Collectors.toSet());
  }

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
    try {
      return blocks(problem, element, kind, StructureRoles.ALL);
    } catch (LoweringRefusal unreadable) {
      return Optional.empty();
    }
  }

  /// A caller outside this component needs the class of a missing role in its refusal.
  static Optional<Blocks> blocks(
      Problem problem, Name element, Supports.Below.Kind kind, List<Role> roles)
      throws LoweringRefusal {
    boolean structure =
        switch (kind) {
          case ROADWAY -> false;
          case BUILT -> true;
          case BESIDE, BLOCKS, WATER ->
              throw new IllegalArgumentException(
                  "An element is crossed as ROADWAY or BUILT, not as " + kind + ".");
        };
    Set<Position> surface = structure ? Set.of() : surface(problem, element);
    return written(problem, element, roles)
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
    try {
      return written(problem, name, StructureRoles.ALL)
          .orElseThrow(() -> unreadable(name, line, subject));
    } catch (LoweringRefusal failure) {
      throw unreadable(name, line, subject);
    }
  }

  private static Refusal unreadable(Name name, StructureLine line, StopSubject subject) {
    return new Refusal(
            "Cannot read the blocks of " + name.text() + ". Solve " + name.text() + " again.",
            StructureBlocks.around(line.stations()))
        .at(subject);
  }

  /// Read a named element once. A full solve lowers all its roles. A caller can lower only its own
  /// roles, so a neighbor's returned ground is read as individual cells outside the sweep.
  private static Optional<Written> written(Problem problem, Name name, List<Role> roles)
      throws LoweringRefusal {
    Element element = problem.named(name);
    try {
      boolean own = roles.equals(StructureRoles.ALL);
      var decoding = new ArrayList<>(roles);
      if (!own) decoding.add(StructureRoles.GROUND);
      HostSlots file = HostSlots.read(element.dataFile(StructureMembers.SOLVED.name()), decoding);
      if (!own) return Optional.of(projected(problem, file, roles));
      var forms = file.forms();
      if (forms.isEmpty() && file.cleared().isEmpty()) {
        return Optional.of(new Written(List.of(), Map.of()));
      }
      if (problem.lower(forms) instanceof Lowered lowered) {
        return Optional.of(new Written(file.cleared(), lowered.cells()));
      }
    } catch (LoweringRefusal failure) {
      if (!"stale_solution".equals(failure.getMessage())) throw failure;
    } catch (IllegalArgumentException | IllegalStateException unreadable) {
      // The file or its cells could not be read.
    }
    return Optional.empty();
  }

  /// Read the sweep and individual blocks in the caller's roles. A marking stays a block like any
  /// other, since a structure's own solve passes it only on the road's surface.
  private static Written projected(Problem problem, HostSlots file, List<Role> available)
      throws LoweringRefusal {
    var forms = new ArrayList<Form>();
    var cells = new TreeMap<Position, LoweredCell>();
    var parts = new TreeMap<Position, Part>();
    for (var cell : file.cells()) {
      var part = cell.part();
      if (part == null) {
        continue;
      }
      if (part.role().spatialClass() == SpatialClass.EARTH) {
        cells.put(cell.at(), new LoweredCell(part.content(), Optional.of(part)));
      } else {
        parts.put(cell.at(), part);
      }
    }
    var line = file.line();
    if (line != null) {
      var sweep = line.sweep();
      requireRoles(sweep, available);
      forms.add(sweep);
    }
    if (!parts.isEmpty()) {
      forms.add(new Form.Cells(parts));
    }
    if (!forms.isEmpty()) {
      if (!(problem.lower(forms) instanceof Lowered lowered)) {
        throw new LoweringRefusal("Cannot lower the neighbor in the caller's roles.");
      }
      for (var entry : lowered.cells().entrySet()) {
        if (cells.put(entry.getKey(), entry.getValue()) != null) {
          throw new LoweringRefusal("The neighbor's ground overlaps its sweep.");
        }
      }
    }
    return new Written(file.cleared(), cells);
  }

  /// A returned block or open water cannot occur in this sweep. Refuse that file before the
  /// caller's lowerer ever sees another component's role.
  private static void requireRoles(Form.Sweep sweep, List<Role> available) throws LoweringRefusal {
    for (var key : sweep.keys()) {
      for (var section : key.sections()) {
        requireRole(section.part(), available);
      }
    }
    for (var brace : sweep.braces()) {
      requireRoles(brace.parts(), available);
      if (brace.joints().isPresent()) {
        requireRoles(brace.joints().get(), available);
      }
    }
  }

  private static void requireRoles(Brace.Parts parts, List<Role> available) throws LoweringRefusal {
    for (var part : List.of(parts.flat(), parts.gentle(), parts.diagonal(), parts.steep())) {
      requireRole(part, available);
    }
  }

  private static void requireRole(Part part, List<Role> available) throws LoweringRefusal {
    if (!available.contains(part.role())) {
      throw new LoweringRefusal(
          "The caller lacks the " + part.role().spatialClass().text() + " role.");
    }
  }

  /// The blocks of those roadways under which the element's own formation asks for ground. A road
  /// asks where it stands on the ground, built or not, so a roadway over any other column has air
  /// under it, or belongs to an element that says nothing of the ground.
  static Set<Position> onGround(Problem problem, List<Supports.Below> roads) {
    var cells = new LinkedHashSet<Position>();
    for (Supports.Below road : roads) {
      Set<Position> columns = columnsAsked(problem.named(road.name()));
      addStanding(cells, road, columns);
    }
    return cells;
  }

  /// A column counts for each height of the element there, even where it crosses itself.
  static void addStanding(Set<Position> cells, Supports.Below road, Set<Position> columns) {
    for (Position cell : road.cells()) {
      if (columns.contains(column(cell))) {
        cells.add(cell);
      }
    }
  }

  static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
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
