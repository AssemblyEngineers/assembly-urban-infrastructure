package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Wall;
import urban_infrastructure.Weir;

/// What a wall's design asks for, read and checked before anything is laid.
///
/// @param line the line and the stretch the wall covers
/// @param type its type
/// @param request the request for the type, over the ground of `terrain`
/// @param terrain the ground of the world as it was before the wall
/// @param keepOut the boxes the wall may not touch
/// @param faces whether the wall holds ground at its back
/// @param holds whether the wall holds water
/// @param waterLevel the height of the highest block of water that the wall itself says it holds
/// @param declared the box that the wall declares: the columns of its stretch, widened by how far
///   its thickness, batter, footing, coping, returns and added shape reach, from the bottom of the
///   site to its top
/// @param world the world as it was before the wall
record WallDesign(
    Problem problem,
    StructureLine line,
    StructureType type,
    TypeRequest request,
    WallTerrain terrain,
    KeepOut keepOut,
    boolean faces,
    boolean holds,
    OptionalLong waterLevel,
    Box declared,
    SnapshotWorld world) {
  /// The largest `max_step` that a wall may write.
  private static final long MOST_STEP = 384;

  /// How far what a kit section draws may reach past what the type gives, for the declared box.
  private static final long SECTION_REACH = 64;

  /// Reads the design of the solve's target.
  ///
  /// @throws Refusal when a member holds what a wall cannot be built from
  static WallDesign read(Problem problem, SnapshotWorld world) {
    Element structure = problem.element();
    Name typeName = structure.elementOrDefault(StructureMembers.TYPE);
    Kit kit = structure.kitOrDefault(StructureMembers.KIT);
    Optional<String> kitPath =
        structure.has(StructureMembers.KIT.name())
            ? Optional.empty()
            : Optional.of(StructureMembers.DEFAULT_KIT);
    StructureType type = StructureType.read(problem, typeName, StructureType.Kind.WALL);
    TypeSpec.Wall wall = type.spec().requiredWall();
    // A top that follows the ground takes nothing from the heights of the line.
    StructureLine line =
        StructureLine.read(
            problem,
            structure.has(StructureMembers.CARRIES.name()) || followsLine(structure, wall));
    boolean holds =
        structure.has(Wall.HOLDS.name())
            ? structure.choice(Wall.HOLDS.name()) == 1
            : wall.holdsWater();
    OptionalLong waterLevel = waterLevel(structure, line, type, holds);
    boolean faces = facesBack(structure, wall);

    boolean carries = structure.has(StructureMembers.CARRIES.name());
    TypeDeck deck =
        carries
            ? TypeDeck.carried(
                CarriedDeck.width(problem, structure.element(StructureMembers.CARRIES.name())), 1)
            : TypeDeck.none();
    TypeRequest.Choices choices = choices(structure, line, wall, carries);
    var roles = new TypeRoles(Wall.BODY, Wall.SURFACE, Wall.EDGE, Wall.FIXTURE);
    if (followsLine(structure, wall)) {
      // With the steps of a climbing deck. A carried line has its road's steps already.
      line = stepped(line, wall, choices.maxStep(), Supports.walked(line, problem::lower, roles));
    }

    NaturalGround natural = NaturalGround.read(problem);
    var standing =
        new WallTerrain(
            SupportWorld.of(world, natural, _ -> false, StructureBlocks.WORLD_BOTTOM),
            natural,
            problem.bounds(),
            WallLayout.above(wall, choices),
            holds,
            faces,
            StructureRecord.lowestOfWall(problem));
    // Only a wall that holds water has spillways, and the pools under them.
    WallTerrain terrain =
        holds
            ? standing.over(PoolBeds.of(problem, problem.peers(Weir.KIND), structure.name()), wall)
            : standing;
    KeepOut keepOut = KeepOut.read(problem);
    var request =
        new TypeRequest(line, problem::lower, kit, terrain, roles, deck, choices, kitPath)
            .keeping(keepOut)
            .beside(JoinedEnds.of(problem, line, false));
    return new WallDesign(
        problem,
        line,
        type,
        request,
        terrain,
        keepOut,
        faces,
        holds,
        waterLevel,
        declared(problem.bounds(), line, type.spec(), choices),
        world);
  }

  /// A wall's own choice of face takes precedence over the choice in its type.
  static boolean facesBack(Element structure, TypeSpec.Wall wall) {
    return structure.has(Wall.FACES.name())
        ? structure.choice(Wall.FACES.name()) == 1
        : wall.facesBack();
  }

  /// Whether the top is set from the line and does not follow the ground, as under what the wall
  /// carries it always is.
  boolean followsLine() {
    return problem.element().has(StructureMembers.CARRIES.name())
        || followsLine(problem.element(), type.spec().requiredWall());
  }

  /// Whether the top of a wall is set from its line: with `top = line` or a `top_height`, its own
  /// or its type's.
  private static boolean followsLine(Element structure, TypeSpec.Wall wall) {
    boolean line =
        structure.has(Wall.TOP.name()) ? structure.choice(Wall.TOP.name()) == 1 : wall.topLine();
    return line || structure.has(Wall.TOP_HEIGHT.name()) || wall.topHeight().isPresent();
  }

  /// A stop at a member of the wall, over the line.
  Refusal refuse(Member member, String reason) {
    return refuse(problem.element(), line, member.name(), reason);
  }

  private static Refusal refuse(Element structure, StructureLine line, Name member, String reason) {
    var subject = new StopSubject(structure.name(), member);
    return new Refusal(reason, StructureBlocks.around(line.stations())).at(subject);
  }

  /// The line with the heights of its stations placed so that the top of the wall climbs in steps
  /// of at most `most` blocks where one can be had, as beside a bend.
  static StructureLine stepped(
      StructureLine line, TypeSpec.Wall wall, long most, Supports.Walked walked) {
    return line.stepped(1 - wall.thick(), 0, most, walked, tried -> top(tried, wall, walked));
  }

  /// The columns under the top of the wall along a line, each at the height of every station of the
  /// structure that is over it.
  static List<Position> top(StructureLine line, TypeSpec.Wall wall, Supports.Walked walked) {
    var cells = new ArrayList<Position>();
    for (int station = line.first(); station <= line.last(); station++) {
      long height = line.stations().get(station).y();
      for (long across = 1 - wall.thick(); across <= 0; across++) {
        for (Position at : walked.stretch(across, station)) {
          cells.add(new Position(at.x(), height, at.z()));
        }
      }
    }
    return cells;
  }

  /// The `water_level` of a wall, which only one that holds water may write.
  private static OptionalLong waterLevel(
      Element structure, StructureLine line, StructureType type, boolean holds) {
    if (!structure.has(Wall.WATER_LEVEL.name())) {
      return OptionalLong.empty();
    }
    if (!holds) {
      String reason =
          "The wall "
              + structure.name().text()
              + " has a water_level and holds no water, "
              + (structure.has(Wall.HOLDS.name())
                  ? "as it says itself"
                  : "as its type " + type.name().text() + " says")
              + ". Leave water_level out, or use a wall that holds water.";
      throw refuse(structure, line, Wall.WATER_LEVEL.name(), reason);
    }
    return OptionalLong.of(structure.integer(Wall.WATER_LEVEL.name()));
  }

  private static TypeRequest.Choices choices(
      Element structure, StructureLine line, TypeSpec.Wall wall, boolean carries) {
    Optional<String> top =
        structure.has(Wall.TOP.name())
            ? Optional.of(structure.choice(Wall.TOP.name()) == 1 ? "line" : "crest")
            : Optional.empty();
    OptionalLong topUp = number(structure, line, Wall.TOP_UP, 0, 384);
    OptionalLong topHeight = number(structure, line, Wall.TOP_HEIGHT, 1, 384);
    if (carries) {
      for (Member member : List.of(Wall.TOP, Wall.TOP_UP, Wall.TOP_HEIGHT)) {
        if (structure.has(member.name())) {
          throw refuse(
              structure,
              line,
              member.name(),
              "The wall "
                  + structure.name().text()
                  + " has "
                  + member.name().text()
                  + " beside carries. Its top is directly under the deck of what it carries, so"
                  + " leave "
                  + member.name().text()
                  + " out.");
        }
      }
      // The deck is at the line's height, and a coping goes between it and the wall's top.
      topHeight = OptionalLong.of(wall.coping().isPresent() ? -2 : -1);
    } else if (structure.has(Wall.TOP_UP.name()) && followsLine(structure, wall)) {
      throw refuse(
          structure,
          line,
          Wall.TOP_UP.name(),
          "The wall "
              + structure.name().text()
              + " has top_up, which raises a top that follows the ground, and its top is set from"
              + " the line by top = line or top_height, its own or its type's. Leave top_up out.");
    }
    OptionalLong step = number(structure, line, Wall.MAX_STEP, 1, MOST_STEP);
    return new TypeRequest.Choices(
        OptionalLong.empty(),
        top,
        topUp,
        topHeight,
        number(structure, line, Wall.RETURNS, 0, 64),
        Optional.empty(),
        step.orElse(1),
        List.of());
  }

  private static OptionalLong number(
      Element structure, StructureLine line, Member member, long least, long most) {
    if (!structure.has(member.name())) {
      return OptionalLong.empty();
    }
    long written = structure.integer(member.name());
    if (written < least || written > most) {
      throw refuse(
          structure,
          line,
          member.name(),
          "The "
              + member.name().text()
              + " of "
              + structure.name().text()
              + " is "
              + written
              + ". Write from "
              + least
              + " to "
              + most
              + ", or leave it out.");
    }
    return OptionalLong.of(written);
  }

  private static Box declared(
      Box site, StructureLine line, TypeSpec spec, TypeRequest.Choices choices) {
    TypeSpec.Wall wall = spec.requiredWall();
    Ratio batter =
        wall.batter().compareTo(wall.batterBack()) >= 0 ? wall.batter() : wall.batterBack();
    long reach =
        wall.thick()
            + batter.times(site.max().y() - site.min().y()).floor()
            + wall.footingOut()
            + wall.copingOut()
            + choices.returns().orElse(wall.returns())
            + decoration(spec)
            // A column beside a line that runs on a slant is not square to a station.
            + 1;
    List<Position> stations = line.stations().subList(line.first(), line.last() + 1);
    Box stretch = StructureBlocks.around(stations);
    var min =
        new Position(
            Math.max(site.min().x(), stretch.min().x() - reach),
            Math.max(site.min().y(), StructureBlocks.WORLD_BOTTOM),
            Math.max(site.min().z(), stretch.min().z() - reach));
    var max =
        new Position(
            Math.min(site.max().x(), stretch.max().x() + reach),
            site.max().y(),
            Math.min(site.max().z(), stretch.max().z() + reach));
    return new Box(min, max);
  }

  /// How far the guides, buttresses and sections of a type reach across.
  private static long decoration(TypeSpec spec) {
    long reach = 0;
    for (TypeSpec.Guide guide : spec.guides()) {
      reach = Math.max(reach, Math.abs(guide.across()) + guide.wide());
    }
    for (TypeSpec.Support support : spec.supports()) {
      reach =
          Math.max(
              reach,
              Math.abs(support.across())
                  + support.wide()
                  + Math.max(support.capOut(), support.footingOut()));
    }
    return spec.sections().isEmpty() ? reach : reach + SECTION_REACH;
  }
}
