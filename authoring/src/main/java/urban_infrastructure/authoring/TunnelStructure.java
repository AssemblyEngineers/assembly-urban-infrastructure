package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Tunnel;
import urban_infrastructure.authoring.check.CheckBore;
import urban_infrastructure.authoring.check.CheckKind;

/// What a tunnel gives the shared solve of [StructureSolver]: a bore of its type, lined as
/// `docs/types.md` says, along its line.
final class TunnelStructure extends StructureDesign {
  /// The widest clear space, as a type's `clear_width`.
  private static final long WIDEST = 65;

  private static final long MOST_COVER = 384;

  private static final Comparator<Position> COLUMNS =
      Comparator.comparingLong(Position::x).thenComparingLong(Position::z);

  private static final List<String> ALSO_NATURAL =
      Stream.of(
              "ice",
              "packed_ice",
              "snow_block",
              "powder_snow",
              "moss_block",
              "dripstone_block",
              "pointed_dripstone",
              "amethyst_block",
              "budding_amethyst",
              "small_amethyst_bud",
              "medium_amethyst_bud",
              "large_amethyst_bud",
              "amethyst_cluster",
              "calcite",
              "smooth_basalt",
              "sculk",
              "sculk_vein",
              "sculk_catalyst",
              "sculk_sensor",
              "sculk_shrieker",
              "raw_iron_block",
              "raw_copper_block",
              "raw_gold_block",
              "infested_stone",
              "infested_deepslate",
              "infested_cobblestone",
              "infested_stone_bricks",
              "infested_mossy_stone_bricks",
              "infested_cracked_stone_bricks",
              "infested_chiseled_stone_bricks",
              "cobweb",
              "magma_block",
              "brown_mushroom_block",
              "red_mushroom_block",
              "mushroom_stem")
          .map(name -> "minecraft:" + name)
          .toList();

  private final Problem problem;
  private final StructureLine line;
  private final StructureType type;
  private final TypeRequest request;
  private final KeepOut keepOut;
  private final CarriedDeck.Cells carried;

  private final List<Supports.Below> crossed;

  /// The least ground over the lining.
  private final long minCover;

  /// The clear space, empty until the layout is laid.
  private List<Position> bore = List.of();

  /// What the last solve asked of an earthwork.
  private final TunnelCover.Asked asked;

  /// The ground over the lining, once the site is looked at.
  private TunnelProfile profile;

  /// The covered stretches, once the site is looked at.
  private TunnelCover cover;

  /// The covered stations with nothing under a column of theirs.
  private boolean[] unfounded = new boolean[0];

  private TunnelStructure(
      Problem problem,
      StructureLine line,
      StructureType type,
      TypeRequest request,
      KeepOut keepOut,
      CarriedDeck.Cells carried,
      List<Supports.Below> crossed,
      long minCover) {
    this.problem = problem;
    this.asked = TunnelCover.before(problem.element());
    this.crossed = crossed;
    this.minCover = minCover;
    this.line = line;
    this.type = type;
    this.request = request;
    this.keepOut = keepOut;
    this.carried = carried;
  }

  /// Reads the tunnel that the solve is of.
  ///
  /// @throws Refusal when the design cannot be built from
  static TunnelStructure read(Problem problem, SnapshotWorld before) {
    Element structure = problem.element();
    StructureLine line = StructureLine.read(problem);
    Name typeName = structure.elementOrDefault(StructureMembers.TYPE);
    StructureType type = StructureType.read(problem, typeName, StructureType.Kind.TUNNEL);
    OptionalLong clearWidth = member(structure, line, Tunnel.CLEAR_WIDTH, 1, WIDEST);
    OptionalLong minCover = member(structure, line, Tunnel.MIN_COVER, 2, MOST_COVER);
    boolean carries = structure.has(StructureMembers.CARRIES.name());
    TypeDeck deck = carries ? hostDeck(problem, structure, line) : TypeDeck.none();
    CarriedDeck.Cells carried = carries ? CarriedDeck.cells(problem, line) : CarriedDeck.Cells.NONE;

    Kit kit = structure.kitOrDefault(StructureMembers.KIT);
    Optional<String> kitPath =
        structure.has(StructureMembers.KIT.name())
            ? Optional.empty()
            : Optional.of(StructureMembers.DEFAULT_KIT);
    Optional<Name> section =
        structure.has(StructureMembers.SECTION.name())
            ? Optional.of(structure.name(StructureMembers.SECTION.name()))
            : Optional.empty();
    var choices =
        new TypeRequest.Choices(
            OptionalLong.empty(),
            Optional.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            section);
    KeepOut keepOut = KeepOut.read(problem);
    var request =
        new TypeRequest(
                line,
                problem::lower,
                kit,
                // A tunnel has no supports and no founded portal, so no ground is read for it.
                Ground.level(problem.bounds().min().y()),
                new TypeRoles(
                    StructureRoles.BODY,
                    StructureRoles.SURFACE,
                    StructureRoles.EDGE,
                    StructureRoles.FIXTURE),
                deck,
                choices,
                kitPath)
            .keeping(keepOut);
    return new TunnelStructure(
        problem,
        line,
        type.forTunnel(clearWidth),
        request,
        keepOut,
        carried,
        StructureCrossings.read(problem, Tunnel.CROSSES, line, ""),
        minCover.orElse(type.minCover()));
  }

  private static OptionalLong member(
      Element structure, StructureLine line, Member member, long least, long most) {
    if (!structure.has(member.name())) {
      return OptionalLong.empty();
    }
    long value = structure.integer(member.name());
    if (value < least || value > most) {
      throw refuse(
          structure,
          line,
          member,
          member.name().text()
              + " of the tunnel "
              + structure.name().text()
              + " is "
              + value
              + ", and it takes "
              + least
              + " to "
              + most
              + ".");
    }
    return OptionalLong.of(value);
  }

  private static TypeDeck hostDeck(Problem problem, Element structure, StructureLine line) {
    Name host = structure.element(StructureMembers.CARRIES.name());
    long width = CarriedDeck.width(problem, host);
    if (width > WIDEST) {
      throw refuse(
          structure,
          line,
          StructureMembers.CARRIES,
          "The deck of "
              + host.text()
              + " is "
              + width
              + " blocks wide, and a tunnel carries at most "
              + WIDEST
              + ".");
    }
    return TypeDeck.carried(width, 1);
  }

  private static Refusal refuse(
      Element structure, StructureLine line, Member member, String reason) {
    return new Refusal(reason, StructureBlocks.around(line.stations()))
        .at(new StopSubject(structure.name(), member.name()));
  }

  @Override
  protected String word() {
    return "tunnel";
  }

  @Override
  protected SolvedInputs inputs() {
    return Tunnel.inputs(problem.element());
  }

  @Override
  protected StructureLine line() {
    return line;
  }

  @Override
  protected KeepOut keepOut() {
    return keepOut;
  }

  /// The columns of the stretch, widened by the clear space, the lining and everything that the
  /// type draws beside them, as high and as low as that, within the site. It comes from the line
  /// and the type and not from the cells laid, so that the check can find a layout wrong.
  @Override
  protected Box declared() {
    TypeSpec spec = type.spec();
    TypeSpec.Tunnel tunnel = spec.tunnel();
    long width =
        tunnel.clearWidth().orElse(request.deck() instanceof TypeDeck.Carried c ? c.width() : 1);
    long beside = 0;
    for (TypeSpec.Guide guide : spec.guides()) {
      beside = Math.max(beside, Math.abs(guide.across()) + guide.wide());
    }
    for (TypeSpec.Drawn record : spec.sections()) {
      beside = Math.max(beside, Math.abs(record.across()));
    }
    // What a section of the kit draws past the clear space is within this.
    long reach = width / 2 + tunnel.lining().size() + beside + 32;
    Box stretch = StructureBlocks.around(line.stations().subList(line.first(), line.last() + 1));
    Box site = problem.bounds();
    var min =
        new Position(
            Math.max(site.min().x(), stretch.min().x() - reach),
            Math.max(site.min().y(), stretch.min().y() - reach),
            Math.max(site.min().z(), stretch.min().z() - reach));
    var max =
        new Position(
            Math.min(site.max().x(), stretch.max().x() + reach),
            Math.min(site.max().y(), stretch.max().y() + tunnel.clearHeight() + reach),
            Math.min(site.max().z(), stretch.max().z() + reach));
    return new Box(min, max);
  }

  @Override
  protected TypeLayout lay() {
    TypeLayout layout = TypeLayout.lay(type, request);
    bore = layout.clear();
    return layout;
  }

  @Override
  List<Position> emptied() {
    return bore;
  }

  /// What the game makes and hardly anybody builds with. The tunnel takes these as it takes rock,
  /// and none of them bears a support.
  @Override
  List<String> alsoNatural() {
    return ALSO_NATURAL;
  }

  @Override
  List<String> replaces() {
    return Stream.concat(ALSO_NATURAL.stream(), VanillaTraits.foliage().stream().sorted()).toList();
  }

  /// A tree that reaches into the bore is felled whole.
  @Override
  List<Position> headroom() {
    return bore;
  }

  @Override
  CheckKind check() {
    return CheckKind.TUNNEL;
  }

  /// The columns of the clear space that the layout made, and the two ends of the line. A column
  /// has one record for each pass of the line beside it, so that a line that passes over itself is
  /// looked at on each level.
  @Override
  Optional<CheckBore> bore() {
    TypeSpec.Tunnel tunnel = type.spec().tunnel();
    long width =
        tunnel.clearWidth().orElse(request.deck() instanceof TypeDeck.Carried c ? c.width() : 1);
    Map<Position, List<Long>> laid = new TreeMap<>(COLUMNS);
    for (Position at : bore) {
      laid.computeIfAbsent(new Position(at.x(), 0, at.z()), _ -> new ArrayList<>()).add(at.y());
    }
    Map<Position, List<Integer>> along = new HashMap<>();
    for (int station = line.first(); station <= line.last(); station++) {
      Position at = line.stations().get(station);
      along.computeIfAbsent(new Position(at.x(), 0, at.z()), _ -> new ArrayList<>()).add(station);
    }
    var columns = new ArrayList<CheckBore.Column>();
    long near = width / 2 + 2;
    laid.forEach((column, heights) ->
        columns.addAll(passes(column, heights, near(along, column, near), 4 * near)));
    Set<Position> planned =
        crossed.stream()
            .flatMap(road -> road.cells().stream())
            .collect(Collectors.toCollection(LinkedHashSet::new));
    return Optional.of(
        new CheckBore(
            columns,
            tunnel.clearHeight(),
            List.of(mouth(line.first(), -1), mouth(line.last(), 1)),
            width + 2,
            minCover,
            planned,
            cover.columns().stream().map(TunnelStructure::covered).toList()));
  }

  private static CheckBore.Covered covered(TunnelCover.Column column) {
    return new CheckBore.Covered(
        column.at(), column.top(), column.from(), column.to(), column.refilled());
  }

  /// The stations within `near` of a column along x and z, in order along the line.
  private static List<Integer> near(
      Map<Position, List<Integer>> along, Position column, long near) {
    var found = new ArrayList<Integer>();
    for (long x = -near; x <= near; x++) {
      for (long z = -near; z <= near; z++) {
        var at = new Position(column.x() + x, 0, column.z() + z);
        found.addAll(along.getOrDefault(at, List.of()));
      }
    }
    Collections.sort(found);
    return found;
  }

  /// The records of one column. The stations beside it are one pass while the line does not leave
  /// it for more than `gap` of them, and a pass has a record where the layout cleared a block at
  /// its height.
  private List<CheckBore.Column> passes(
      Position column, List<Long> heights, List<Integer> near, long gap) {
    var passes = new ArrayList<CheckBore.Column>();
    int from = 0;
    for (int next = 1; next <= near.size(); next++) {
      if (next < near.size() && near.get(next) - near.get(next - 1) <= gap) {
        continue;
      }
      record(column, heights, near.subList(from, next), passes.size()).ifPresent(passes::add);
      from = next;
    }
    return passes;
  }

  /// A column of the clear space on one pass, at the floor of the nearest of its stations and with
  /// the floors that the line has beside it, or none where the layout cleared nothing there.
  private Optional<CheckBore.Column> record(
      Position column, List<Long> heights, List<Integer> stations, int pass) {
    long floor = 0;
    long nearest = Long.MAX_VALUE;
    long lowest = Long.MAX_VALUE;
    long highest = Long.MIN_VALUE;
    for (int station : stations) {
      Position at = line.stations().get(station);
      long x = at.x() - column.x();
      long z = at.z() - column.z();
      if (x * x + z * z < nearest) {
        nearest = x * x + z * z;
        floor = at.y() + 1;
      }
      lowest = Math.min(lowest, at.y() + 1);
      highest = Math.max(highest, at.y() + 1);
    }
    long bottom = lowest;
    long top = highest + type.spec().tunnel().clearHeight() - 1;
    if (heights.stream().noneMatch(y -> y >= bottom && y <= top)) {
      return Optional.empty();
    }
    var at = new Position(column.x(), floor, column.z());
    return Optional.of(new CheckBore.Column(at, lowest, highest, pass));
  }

  /// The end at a station, `out` being -1 at the near one and 1 at the far one. The way out of it
  /// is along the leg of the line that it is on, as the layout takes it.
  private CheckBore.Mouth mouth(int station, int out) {
    List<Position> corners = line.corners();
    Position at = line.stations().get(station);
    int leg = Closing.leg(corners, at);
    Position from = corners.get(leg);
    Position to = corners.get(leg + 1);
    return new CheckBore.Mouth(at, out * (to.x() - from.x()), out * (to.z() - from.z()));
  }

  @Override
  CarriedDeck.Cells carriedDeck(Problem solve) {
    return carried;
  }

  /// Stops at a build in the tunnel's way, at a void that is longer than a bored stretch may run
  /// through, where the ground over the lining is thinner than it has to be and cannot be made up,
  /// and where a covered stretch asks for what an earthwork cannot keep.
  @Override
  void requireSite(
      StructureContext context, StructureRecord record, TypeLayout layout, Lowered lowered) {
    var survey = new TunnelSurvey(context, record, crossed, bore, lowered);
    survey.requireClear(context.subject());
    TunnelProfile natural = survey.profile(minCover);
    cover = TunnelCover.of(survey, natural, type.method(), minCover, asked);
    survey.requireShortVoids(
        context.subject(), type.spec().tunnel().maxVoid(), type.name().text(), cover::covered);
    unfounded = survey.unfounded(cover::covered);
    profile = cover.after(natural);
    requireCover(context);
    cover.require(context.subject(), survey, line);
  }

  @Override
  protected void claim(StructureFormation formation, TypeLayout layout, Lowered lowered) {
    cover.claim(formation);
  }

  /// The half of a plant over the roof of a covered column, where an earthwork puts the ground.
  @Override
  boolean givesUp(Position half) {
    return cover.over(half);
  }

  private void requireCover(StructureContext context) {
    int station = profile.firstBelow(minCover);
    if (station < 0) {
      return;
    }
    long cover = profile.cover()[station];
    Position roof = profile.at()[station];
    var above = new Position(roof.x(), roof.y() + 1, roof.z());
    String under = profile.under()[station];
    // Deeper adds the block at the top of the lining to what is under a cave, where there was one.
    boolean deeper =
        !TunnelProfile.CAVE.equals(under)
            || context.block(roof).filter(CheckBore::covers).isPresent();
    String reason =
        context.subject()
            + " has "
            + cover
            + (cover == 1 ? " block" : " blocks")
            + " of ground over its lining at station "
            + station
            + ", at "
            + StructureBlocks.told(above)
            + ", and needs "
            + minCover
            + (under == null ? "" : ". Above that is " + under)
            + (deeper ? ". Move the line deeper." : ". Move the line.");
    throw new Refusal(reason, new Box(above, above)).at(line.source());
  }

  /// The length, the least cover and where it is, and the cover along the line. Of a tunnel with a
  /// covered stretch it also says the method of each stretch and the ground that it asks for, and
  /// there the cover is what it is once an earthwork has put that ground.
  @Override
  protected String summary(TypeLayout layout, List<Position> felled) {
    int length = line.last() - line.first() + 1;
    int station = profile.thinnest();
    return opening()
        + " tunnel of "
        + type.name().text()
        + ", "
        + length
        + " blocks long. The least cover is "
        + profile.cover()[station]
        + " blocks, at station "
        + station
        + ", "
        + StructureBlocks.told(profile.at()[station])
        + "."
        + (felled.isEmpty() ? "" : " Trees felled: " + felled.size() + ".")
        + (cover.any() ? covering() : "")
        + " Cover by station: "
        + profile.told()
        + ".";
  }

  private String opening() {
    if (!cover.any()) {
      return "A bored";
    }
    return type.method().equals("covered") ? "A covered" : "A";
  }

  private String covering() {
    var covering = new StringBuilder(" Method by station: ").append(cover.methods()).append('.');
    String needed = cover.needed();
    if (!needed.isEmpty()) {
      covering
          .append(" An earthwork that lists it in fits puts the ground over each covered stretch,")
          .append(" up to Y by station: ")
          .append(needed)
          .append('.');
    }
    String over = stretches(unfounded);
    if (!over.isEmpty()) {
      covering.append(" Nothing is under the box at stations ").append(over).append('.');
    }
    return covering.toString();
  }

  /// The runs of stations that are marked, such as `3, 5 to 9`.
  private static String stretches(boolean[] marked) {
    var told = new StringBuilder();
    int from = -1;
    for (int station = 0; station <= marked.length; station++) {
      boolean in = station < marked.length && marked[station];
      if (in && from < 0) {
        from = station;
      } else if (!in && from >= 0) {
        told.append(told.isEmpty() ? "" : ", ").append(from);
        if (station - 1 > from) {
          told.append(" to ").append(station - 1);
        }
        from = -1;
      }
    }
    return told.toString();
  }
}
