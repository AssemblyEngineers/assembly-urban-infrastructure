package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.SolvedMember;
import org.assemblyengine.authoring.api.Solver;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Fixtures;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSupport;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.authoring.check.CheckClearance;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckReport;
import urban_infrastructure.authoring.check.CheckRequest;
import urban_infrastructure.authoring.check.CheckWorld;
import urban_infrastructure.authoring.check.StructureCheck;

/// Places the parts of a `fixtures` element. A spot that cannot take its part is skipped and saved
/// with its reason, and a member that cannot be read stops the solve.
///
/// [FixtureSpots] says where parts are wanted, [FixturePlacement] stands them, [FixtureRuns] joins
/// them, [StructureWater] says which of their blocks hold water, [FixtureChanges] plans what else
/// changes, and the independent [check][StructureCheck] looks at the finished cells. The ground
/// history is that of every structure, so parts that move give back what they covered.
///
/// Fixtures that are [taken out][StructureMembers#REMOVE], and those whose host is, lay nothing and
/// give back every cell that their history holds.
final class FixtureSolver implements Solver {
  private static final int REVISION = 1;

  /// What a solve found out about the cells that its host empties.
  private static final class Reached {
    /// Those that a part was held off.
    final Set<Position> refused = new TreeSet<>(FixtureChanges.ORDER);

    /// Those of all cells that the parts take.
    Set<Position> laid = Set.of();
  }

  @Override
  public Outcome solve(Problem problem, Job job) {
    return StandingCheck.solve(problem, FixtureSolver::solved);
  }

  private static Outcome solved(Problem problem) {
    try {
      if (TakeOut.removed(problem.element()) || TakeOut.carriesRemoved(problem)) {
        return takeOut(problem);
      }
      Map<Position, BlockState> held = heldByHost(problem);
      var first = new Reached();
      Outcome outcome = solve(as(problem, held), held.keySet(), first);
      Set<Position> given = givenUp(problem, held, first);
      return given.size() == held.size()
          ? outcome
          : solve(bare(problem, given, held), given, new Reached());
    } catch (Refusal refused) {
      return refused.stopped();
    } catch (SolvedWriter.TooLarge | SolvedWriter.Unlayable unwritable) {
      boolean carries = problem.element().has(StructureMembers.CARRIES.name());
      Name line = (carries ? StructureMembers.CARRIES : StructureMembers.PATH).name();
      return stopped(problem, requireNonNull(unwritable.getMessage()), line);
    }
  }

  /// Gives back what the fixtures built. The solved file of their host is read only for the cells
  /// that the host's own plan writes, which are not for the fixtures to write as well.
  private static Solution takeOut(Problem problem) {
    Map<Position, BlockState> held = heldByHost(problem);
    Problem shown = as(problem, held);
    StructureRecord record = StructureRecord.ofFixtures(shown);
    SnapshotWorld before = record.before();
    Map<Position, BlockState> hosts = FixtureSpots.written(shown);
    hosts.putAll(held);
    var world =
        new FixtureWorld(
            record.beforeItsWater(),
            NaturalGround.read(shown),
            hosts,
            Set.of(),
            taken -> stranded(shown, record, before, taken),
            under -> givesWay(shown, record, before, under),
            new TreeSet<>(FixtureChanges.ORDER));

    var nothing = new Lowered(Map.of(), Map.of());
    FixtureChanges emptied =
        FixtureChanges.of(shown, world, StructureRecord.ofFixtures(shown), Map.of(), Set.of());
    StructureWater.Water water =
        StructureWater.of(
            at -> StructureBlocks.block(before, at),
            record,
            nothing,
            emptied.asWaterFindsThem(),
            Map.of(),
            _ -> false);
    FixtureChanges changes = FixtureChanges.of(shown, world, record, Map.of(), water.flooded());

    Element element = problem.element();
    ByteBuffer formation = TakeOut.formation(record);
    ByteBuffer file =
        SolvedWriter.write(
            REVISION,
            Fixtures.inputs(element),
            formation,
            (SolvedLine) null,
            changes.cells(),
            List.of());
    String summary =
        takenOut(element, changes.cells())
            + StructureBlocks.unsupported(Reread.captured(shown), changes.unsupported());
    return new Solution(
        StructureMembers.SOLVED.name(),
        file,
        summary,
        List.of(),
        List.of(record.encode(file)),
        List.of(),
        List.of(new SolvedMember(StructureMembers.FORMATION.name(), formation)));
  }

  private static String takenOut(Element element, List<SolvedCell> cells) {
    boolean itself = TakeOut.removed(element);
    String why =
        itself
            ? ""
            : " with "
                + element.element(StructureMembers.CARRIES.name()).text()
                + ", which is taken out";
    String taken = "Takes out the fixtures " + element.name().text() + why + ": ";
    long blocks = TakeOut.goingBack(cells);
    if (blocks == 0) {
      return taken + "there is nothing to give back.";
    }
    String back = TakeOut.blocksGoing(blocks) + " back to what was there before them.";
    return itself
        ? taken
            + back
            + " Once the plan is applied and one more solve writes nothing, the element can be"
            + " deleted."
        : taken + back;
  }

  /// What a solve has placed.
  record Layout(
      FixtureSpots spots,
      List<FixturePlacement.Place> places,
      List<FixtureRuns.Run> runs,
      Map<Position, Part> set) {}

  /// The problem that shows these blocks at their cells.
  private static Problem as(Problem problem, Map<Position, BlockState> shown) {
    return shown.isEmpty() ? problem : new Reread(problem, shown);
  }

  /// The problem with nothing in these cells, but for those of `held`, which show their own blocks.
  private static Problem bare(
      Problem problem, Set<Position> cells, Map<Position, BlockState> held) {
    var shown = new TreeMap<Position, BlockState>(FixtureChanges.ORDER);
    cells.forEach(at -> shown.put(at, new BlockState("minecraft:air", Map.of())));
    shown.putAll(held);
    return as(problem, shown);
  }

  /// The cells that the fixtures' last formation claims and in which a block of the host stands all
  /// the same, each with the block that the formation claims as the first one there. So it is where
  /// fixtures that moved down were accepted and are not built: their new places are where the
  /// host's old blocks stand until its plan takes them away. That is no change of the ground, so
  /// every solve reads such a cell as it was before the fixtures. The Engine says whose a block is,
  /// and is asked only about the claimed cells that hold a block which the history does not know.
  private static Map<Position, BlockState> heldByHost(Problem problem) {
    var held = new TreeMap<Position, BlockState>(FixtureChanges.ORDER);
    if (!problem.element().has(StructureMembers.CARRIES.name())) {
      return held;
    }

    StructureRecord record = StructureRecord.ofFixtures(problem);
    List<Position> unknown = record.foreign(List.of(), NaturalGround.read(problem));
    if (!unknown.isEmpty()) {
      Name host = problem.element().element(StructureMembers.CARRIES.name());
      problem
          .builders(unknown.stream().sorted(FixtureChanges.ORDER).toList())
          .forEach((at, builder) -> {
            if (builder.element().equals(host)) {
              held.put(at, record.claimedAt(at));
            }
          });
    }
    return held;
  }

  /// The cells that the host empties which the fixtures may stand in all the same: those of `held`,
  /// and those of its own blocks that it takes down, such as a deck that comes down. The Engine
  /// says whose a block is, and is asked only about the cells that a part would take.
  private static Set<Position> givenUp(
      Problem problem, Map<Position, BlockState> held, Reached first) {
    var given = new LinkedHashSet<>(held.keySet());
    if (first.refused.isEmpty()) {
      return given;
    }
    NaturalGround ground = NaturalGround.read(problem);
    Map<Position, BlockState> taken = FixtureSpots.taken(problem);
    Set<Position> blocks =
        first.refused.stream()
            .filter(at ->
                taken.containsKey(at) && ground.kindOf(taken.get(at)) == NaturalGround.Kind.NONE)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    if (blocks.isEmpty()) {
      return given;
    }

    var tried = new Reached();
    var all = new LinkedHashSet<>(given);
    all.addAll(blocks);
    try {
      solve(bare(problem, all, held), all, tried);
    } catch (Refusal refused) {
      // As far as it got, it says which cells the parts would take.
    }
    // A record of its own, since a solve finishes the history of the one that it has.
    StructureRecord own = StructureRecord.ofFixtures(problem);
    var asked = new ArrayList<Position>();
    blocks.stream()
        .filter(tried.laid::contains)
        .forEach(at -> {
          if (own.wrote(at)) {
            given.add(at);
          } else {
            asked.add(at);
          }
        });
    if (!asked.isEmpty()) {
      Name host = problem.element().element(StructureMembers.CARRIES.name());
      problem
          .builders(asked)
          .forEach((at, builder) -> {
            if (builder.element().equals(host)) {
              given.add(at);
            }
          });
    }
    return given;
  }

  private static Outcome solve(Problem problem, Set<Position> given, Reached reached) {
    StructureRecord record = StructureRecord.ofFixtures(problem);
    SnapshotWorld before = record.before();
    FixtureSpots read = FixtureSpots.read(problem);
    FixtureSpots spots = given.isEmpty() ? read : read.givenUp(given);
    Element element = problem.element();
    Kit kit = element.kitOrDefault(StructureMembers.KIT);
    FixtureParts parts = FixtureParts.read(problem, kit, spots);
    Optional<Part> link = link(problem, kit);

    NaturalGround ground = NaturalGround.read(problem);
    var world =
        new FixtureWorld(
            record.beforeItsWater(),
            ground,
            spots.host(),
            spots.cleared(),
            taken -> stranded(problem, record, before, taken),
            under -> givesWay(problem, record, before, under),
            reached.refused);
    Set<Position> roadway = parts.clearance(spots);
    FixtureLimits limits = FixtureLimits.read(problem, roadway);
    Function<Pouring, Layout> laying =
        pouring -> layout(spots, parts, link, world, limits, pouring);

    Watered watered = watered(problem, laying, world, record, before);
    Layout layout = watered.layout();
    reached.laid = watered.lowered().cells().keySet();
    FixtureChanges changes =
        FixtureChanges.of(
            problem, world, record, states(watered.lowered()), watered.water().flooded());
    var cells = new ArrayList<SolvedCell>(watered.laid());
    cells.addAll(changes.cells());

    Map<Position, LoweredCell> lowered = checked(layout, watered.lowered());
    List<CheckClearance> roads =
        roadway.isEmpty() ? List.of() : List.of(new CheckClearance(roadway, limits.clear()));
    CheckReport report =
        StructureCheck.run(
            new CheckRequest(
                CheckKind.FIXTURES,
                limits.keepOut(),
                lowered,
                changes.removed(),
                declared(problem, layout),
                new CheckWorld(
                    before,
                    FixtureWorld.replaceable(ground),
                    FixtureFooting.solid(ground),
                    StructureBlocks.WORLD_BOTTOM),
                roads,
                List.of(),
                Set.of(),
                spots.host().keySet(),
                Set.of(),
                own(record, changes, lowered.keySet()),
                changes.cleared(),
                changes.flooded(),
                Stream.concat(watered.standing().stream(), changes.flooded().stream())
                    .collect(Collectors.toSet())));
    Optional<Stopped> failed = report.stopped();
    if (failed.isPresent()) {
      return failed.get();
    }

    String summary =
        summary(element, parts, layout, report)
            + StructureBlocks.unsupported(Reread.captured(problem), changes.unsupported());

    ByteBuffer formation = FixtureFormation.of(layout, world, record, problem.bounds().max().y());
    ByteBuffer file = file(problem, formation, layout, cells);
    return new Solution(
        StructureMembers.SOLVED.name(),
        file,
        summary,
        List.of(),
        List.of(record.encode(file)),
        List.of(),
        List.of(new SolvedMember(StructureMembers.FORMATION.name(), formation)));
  }

  private static ByteBuffer file(
      Problem problem, ByteBuffer formation, Layout layout, List<SolvedCell> cells) {
    return SolvedWriter.write(
        REVISION,
        Fixtures.inputs(problem.element()),
        formation,
        line(problem, layout),
        cells,
        List.of(),
        FixtureDrawing.of(layout.spots(), layout.places()));
  }

  /// The cells that the check counts as the element's own: those it lays or takes away where the
  /// ground history says that it built or wetted them, and the cover that goes with them.
  private static Set<Position> own(
      StructureRecord record, FixtureChanges changes, Set<Position> laid) {
    var own = new HashSet<Position>();
    Stream.concat(laid.stream(), changes.removed().stream())
        .filter(at -> record.owns(at) || record.wetted(at))
        .forEach(own::add);
    own.addAll(changes.cover());
    return own;
  }

  /// The spots that have been found to pour water out.
  ///
  /// @param parts those whose part is left out
  /// @param runs those whose run to the next part is left out
  private record Pouring(Set<FixtureSpots.Spot> parts, Set<FixtureSpots.Spot> runs) {}

  /// The parts and the runs with their water.
  ///
  /// @param laid the cells as the solved file saves them
  /// @param lowered what the Engine lowers them to
  /// @param standing the cells of parts that are left with the water they stand with
  private record Watered(
      Layout layout,
      List<SolvedCell> laid,
      Lowered lowered,
      StructureWater.Water water,
      Set<Position> standing) {}

  /// Waterlogs the blocks where the game would, as a structure's are, until no block of theirs is a
  /// new source that could pour out. A part that stands already is left with the water it stands
  /// with. Any other part or run that would pour is left out, which can change the water of the
  /// rest, so the layout is made again.
  private static Watered watered(
      Problem problem,
      Function<Pouring, Layout> laying,
      FixtureWorld world,
      StructureRecord record,
      SnapshotWorld before) {
    var pouring = new Pouring(new HashSet<>(), new HashSet<>());
    var standing = new TreeMap<Position, Boolean>(FixtureChanges.ORDER);
    while (true) {
      Layout layout = laying.apply(pouring);
      var dry =
          layout.set().entrySet().stream()
              .map(cell -> new SolvedCell(cell.getKey(), null, cell.getValue()))
              .toList();
      Lowered lowered = lower(problem, dry);
      // Which cells the plan empties does not depend on where its water is, and it has to be
      // known for that. A record of its own takes what this finds.
      FixtureChanges emptied =
          FixtureChanges.of(
              problem, world, StructureRecord.ofFixtures(problem), states(lowered), Set.of());
      StructureWater.Water water =
          StructureWater.of(
              at -> StructureBlocks.block(before, at),
              record,
              lowered,
              emptied.asWaterFindsThem(),
              standing,
              _ -> false);
      List<Position> sources =
          water.spills().stream()
              .filter(StructureWater.Spill::part)
              .map(StructureWater.Spill::at)
              .toList();
      if (sources.isEmpty()) {
        List<SolvedCell> laid = StructureWater.with(dry, water.wet());
        Lowered wet = water.wet().isEmpty() ? lowered : lower(problem, laid);
        return new Watered(layout, laid, wet, water, standing.keySet());
      }
      for (Position at : sources) {
        Optional<Boolean> stands = stands(record, lowered, at);
        if (stands.isPresent()) {
          standing.put(at, stands.get());
        } else {
          leaveOut(layout, at, pouring);
        }
      }
    }
  }

  /// Whether the block that a cell is to hold stands there already, and is waterlogged.
  private static Optional<Boolean> stands(StructureRecord record, Lowered lowered, Position at) {
    String block = requireNonNull(lowered.cells().get(at)).state().block();
    return record
        .now(at)
        .filter(there -> record.owns(at) && there.block().equals(block))
        .map(there -> there.property("waterlogged", "false").equals("true"));
  }

  /// Marks the part or the run that stands in a cell. One that is left out already stays out for
  /// its own reason, and is tried again if a part it met goes.
  private static void leaveOut(Layout layout, Position at, Pouring pouring) {
    layout.places().stream()
        .filter(place -> place.skip().isEmpty() && place.cells().containsKey(at))
        .forEach(place -> pouring.parts().add(place.spot()));
    layout.runs().stream()
        .filter(run -> run.skip().isEmpty() && run.cells().contains(at))
        .forEach(run -> pouring.runs().add(run.from().spot()));
  }

  /// The Engine's own lowering gives each block the states that the plan will write.
  private static Lowered lower(Problem problem, List<SolvedCell> cells) {
    if (cells.isEmpty()) {
      return new Lowered(Map.of(), Map.of());
    }
    Map<Position, Part> parts =
        cells.stream().collect(Collectors.toMap(SolvedCell::at, SolvedCell::part));
    var lowering = problem.lower(List.of(new Form.Cells(parts)));
    if (lowering instanceof LoweringRefused refused) {
      String reason =
          "The fixtures "
              + problem.element().name().text()
              + " cannot be planned: "
              + String.join(", ", refused.causes())
              + ".";
      throw new Refusal(reason, problem.bounds());
    }
    return (Lowered) lowering;
  }

  private static Map<Position, BlockState> states(Lowered lowered) {
    var states = new TreeMap<Position, BlockState>(FixtureChanges.ORDER);
    lowered.cells().forEach((at, cell) -> states.put(at, cell.state()));
    return states;
  }

  /// The blocks of the runs, or none when the element has no `link`.
  private static Optional<Part> link(Problem problem, Kit kit) {
    Element element = problem.element();
    Name member = Fixtures.LINK.name();
    if (!element.has(member)) {
      return Optional.empty();
    }
    Name role = element.name(member);
    if (!kit.hasRole(role)) {
      String reason =
          "The kit "
              + kit.name().text()
              + " has no role "
              + role.text()
              + ", which the link of "
              + element.name().text()
              + " names.";
      throw new Refusal(reason, problem.bounds()).at(new StopSubject(element.name(), member));
    }
    return Optional.of(Part.of(StructureRoles.FIXTURE, Fixtures.LINK_TAG, kit.role(role)));
  }

  private static Layout layout(
      FixtureSpots spots,
      FixtureParts parts,
      Optional<Part> link,
      FixtureWorld world,
      FixtureLimits limits,
      Pouring pouring) {
    List<FixturePlacement.Place> places =
        FixturePlacement.place(spots, parts, world, limits, pouring.parts());
    var set = new TreeMap<Position, Part>(FixtureChanges.ORDER);
    places.forEach(place -> set.putAll(place.cells()));
    List<FixtureRuns.Run> runs = List.of();
    if (link.isPresent()) {
      runs =
          FixtureRuns.join(
              places,
              world,
              limits,
              Collections.unmodifiableSet(new LinkedHashSet<>(set.keySet())),
              pouring.runs());
      for (FixtureRuns.Run run : runs) {
        run.cells().forEach(at -> set.put(at, link.get()));
      }
    }
    return new Layout(spots, places, runs, set);
  }

  /// The cells as the check reads them. A part's tag ends in its number, and a run's lists the
  /// numbers of the two parts of each run through the cell, which the saved tags do not say.
  private static Map<Position, LoweredCell> checked(Layout layout, Lowered planned) {
    var tags = new TreeMap<Position, String>(FixtureChanges.ORDER);
    List<FixturePlacement.Place> places = layout.places();
    for (int i = 0; i < places.size(); i++) {
      String tag = Fixtures.PART_TAG + "/" + i;
      places.get(i).cells().keySet().forEach(at -> tags.put(at, tag));
    }
    for (FixtureRuns.Run run : layout.runs()) {
      String joins = places.indexOf(run.from()) + ":" + places.indexOf(run.to());
      run.cells()
          .forEach(
              at -> tags.merge(at, Fixtures.LINK_TAG + "/" + joins, (of, _) -> of + "," + joins));
    }
    var checked = new TreeMap<Position, LoweredCell>(FixtureChanges.ORDER);
    layout
        .set()
        .forEach((at, block) -> {
          BlockState state = requireNonNull(planned.cells().get(at)).state();
          var named =
              new Part(
                  block.role(),
                  requireNonNull(tags.get(at)),
                  state,
                  block.firmness(),
                  block.payload());
          checked.put(at, new LoweredCell(state, Optional.of(named)));
        });
    return checked;
  }

  /// What would be left with nothing to hold it were the blocks in some cells gone: what the Engine
  /// would leave floating, and the blocks that need one of those cells next to them. Only a cell
  /// that still holds what it held before the element is taken anew, and what the element itself
  /// put there is held by nothing, since it goes or stays with this solve.
  private static List<Position> stranded(
      Problem problem, StructureRecord record, SnapshotWorld before, Set<Position> taken) {
    List<Position> gone =
        taken.stream()
            .filter(at -> anew(problem, before, at))
            .sorted(FixtureChanges.ORDER)
            .toList();
    if (gone.isEmpty()) {
      return List.of();
    }
    return Stream.concat(problem.stranded(gone).stream(), HeldBlocks.on(before, gone).stream())
        .filter(at -> !record.owns(at))
        .toList();
  }

  private static boolean anew(Problem problem, SnapshotWorld before, Position at) {
    Optional<BlockState> held = StructureBlocks.block(before, at);
    return held.filter(there -> !SupportBlocks.AIR.contains(there.block())).isPresent()
        && held.equals(StructureBlocks.block(problem.world(), at));
  }

  /// Whether the block at a cell lets a falling one into its place, as the Engine judges by its
  /// registry: air, a fluid, fire and a block that it has as replaceable do. A block of sand is put
  /// over the cell and asked after. Stone is put there too: where nothing holds the cells up, both
  /// are left on nothing, and then the Engine has not said.
  ///
  /// It is not asked where a part of the element already stands over the cell. What has been built
  /// may hold up what floated when the place was taken, and the answer would turn. A run that stood
  /// there says nothing of a part.
  private static boolean givesWay(
      Problem problem, StructureRecord record, SnapshotWorld before, Position under) {
    var over = new Position(under.x(), under.y() + 1, under.z());
    return StructureBlocks.block(before, over).isPresent()
        && !standsOwn(problem, record, over)
        && isLeft(problem, over, "minecraft:sand")
        && !isLeft(problem, over, "minecraft:stone");
  }

  private static boolean standsOwn(Problem problem, StructureRecord record, Position at) {
    return record.hadPart(at)
        && record.owns(at)
        && StructureBlocks.block(problem.world(), at)
            .filter(there -> !SupportBlocks.AIR.contains(there.block()))
            .isPresent();
  }

  /// Whether a block put at a cell would be left with nothing to hold it. A registry without the
  /// block says nothing.
  private static boolean isLeft(Problem problem, Position at, String block) {
    return problem
        .defaultBlockState(block)
        .map(put -> problem.stranded(List.of(), Map.of(at, put)).contains(at))
        .orElse(false);
  }

  /// The box that the element declares: its places, widened by how far its part reaches and as high
  /// as the part stands over a raised place. It comes from the places and the part, not from the
  /// cells laid.
  private static Box declared(Problem problem, Layout layout) {
    long reach = 1;
    long down = 4;
    long up = 4;
    for (FixturePlacement.Place place : layout.places()) {
      Position spot = place.spot().at();
      for (Position at : place.cells().keySet()) {
        reach = Math.max(reach, Math.abs(at.x() - spot.x()));
        reach = Math.max(reach, Math.abs(at.z() - spot.z()));
        down = Math.max(down, spot.y() - at.y() + 4);
        up = Math.max(up, at.y() - spot.y() + 1);
      }
    }
    var corners = new ArrayList<Position>();
    for (FixtureSpots.Spot spot : layout.spots().spots()) {
      Position at = spot.at();
      corners.add(new Position(at.x() - reach, at.y() - down, at.z() - reach));
      corners.add(new Position(at.x() + reach, at.y() + up, at.z() + reach));
    }
    return StructureBlocks.around(corners);
  }

  /// The line as a solved file holds it, with a record for each place and each run left out. It has
  /// no section, since a lowerer of fixtures sets only their cells.
  private static SolvedLine line(Problem problem, Layout layout) {
    FixtureSpots spots = layout.spots();
    Element element = problem.element();
    var records = new ArrayList<SolvedSupport>();
    for (FixturePlacement.Place place : layout.places()) {
      records.add(record(place));
    }
    for (FixtureRuns.Run run : layout.runs()) {
      if (run.skip().isPresent()) {
        records.add(
            SolvedSupport.skipped(
                Fixtures.RUN_ENTRY,
                element.name(Fixtures.LINK.name()).text(),
                run.from().spot().station(),
                run.from().spot().side(),
                run.skip().get().token()));
      }
    }

    var path = spots.corners().stream().<Anchor>map(Anchor.At::new).toList();
    var keys = new ArrayList<Key>();
    keys.add(new Key(new Place.Station(0), List.of()));
    if (spots.last() < spots.stations() - 1) {
      keys.add(new Key(new Place.Station(spots.last() + 1), List.of()));
    }
    var sweep =
        new Form.Sweep(
            path, spots.radii(), Path.Laying.WALKED, List.of(), List.of(), keys, List.of());
    return new SolvedLine(spots.stations(), spots.first(), spots.last(), sweep, List.of(), records);
  }

  private static SolvedSupport record(FixturePlacement.Place place) {
    FixtureSpots.Spot spot = place.spot();
    String part = place.part();
    if (place.skip().isPresent()) {
      return SolvedSupport.skipped(
          Fixtures.PART_ENTRY, part, spot.station(), spot.side(), place.skip().get().token());
    }
    var heights = place.cells().keySet().stream().mapToLong(Position::y).summaryStatistics();
    return SolvedSupport.standing(
        Fixtures.PART_ENTRY,
        part,
        spot.station(),
        spot.side(),
        "",
        new int[] {spot.station(), spot.station()},
        new int[] {spot.across(), spot.across()},
        new int[] {(int) heights.getMin(), (int) heights.getMax()});
  }

  /// Names the choice that restores the old slot facing when the default leaves places out.
  private static String summary(
      Element element, FixtureParts parts, Layout layout, CheckReport report) {
    long placed = layout.places().stream().filter(place -> place.skip().isEmpty()).count();
    var text = new StringBuilder();
    text.append(placed)
        .append(" of ")
        .append(layout.places().size())
        .append(layout.places().size() == 1 ? " place takes" : " places take")
        .append(" a part.");
    var skipped = layout.places().stream().flatMap(place -> place.skip().stream()).toList();
    count(text, " Skipped: ", skipped);
    if (parts.defaultRoad() && skipped.contains(FixtureSkip.IN_ROADWAY)) {
      text.append(" The slot faces the road by default. Set faces = line to keep those places.");
    }
    count(
        text,
        " Runs left out: ",
        layout.runs().stream().flatMap(run -> run.skip().stream()).toList());
    text.append(StretchEnds.told(element, layout.spots().first(), layout.spots().last()));
    if (element.has(Fixtures.ROAD_WITHIN.name()) && !parts.facesRoad()) {
      text.append(" road_within is not read, since faces is not road.");
    }
    text.append(" Checked: ").append(String.join(", ", report.ran())).append('.');
    return text.toString();
  }

  private static void count(StringBuilder text, String label, List<FixtureSkip> skips) {
    if (skips.isEmpty()) {
      return;
    }
    var counts =
        skips.stream()
            .collect(Collectors.groupingBy(skip -> skip, TreeMap::new, Collectors.counting()));
    text.append(label)
        .append(
            counts.entrySet().stream()
                .map(entry -> entry.getKey().token() + " " + entry.getValue())
                .collect(Collectors.joining(", ")))
        .append('.');
  }

  private static Stopped stopped(Problem problem, String reason, Name member) {
    var subject = new StopSubject(problem.element().name(), member);
    return new Stopped(reason, List.of(new Stop(reason, problem.bounds(), subject)));
  }
}
