package fixture.walltunnel.authoring;

import earthworks.authoring.NaturalGround;
import fixture.walltunnel.Engine;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.Ground;
import urban_infrastructure.authoring.KeepOut;
import urban_infrastructure.authoring.StructureDesign;
import urban_infrastructure.authoring.StructureLine;
import urban_infrastructure.authoring.StructureType;
import urban_infrastructure.authoring.TypeLayout;
import urban_infrastructure.authoring.TypeRequest;
import urban_infrastructure.authoring.TypeRoles;

/// The test wall, a kind of structure of a component of its own, solved the shared way.
///
/// Its ground is [StandIn], or with `terrain = real` the [Terrain] of the world as it was before
/// the wall.
final class WallDesign extends StructureDesign {
  private final Problem problem;
  private final SnapshotWorld before;
  private final StructureLine line;
  private final StructureType type;
  private final KeepOut keepOut;

  private WallDesign(Problem problem, SnapshotWorld before) {
    this.problem = problem;
    this.before = before;
    this.line = StructureLine.read(problem);
    this.type =
        StructureType.read(
            problem,
            problem.element().elementOrDefault(StructureMembers.TYPE),
            StructureType.Kind.WALL);
    this.keepOut = KeepOut.read(problem);
  }

  /// Reads the wall that the solve is of, over the world as it was before it.
  static WallDesign read(Problem problem, SnapshotWorld before) {
    return new WallDesign(problem, before);
  }

  @Override
  protected String word() {
    return "wall";
  }

  @Override
  protected SolvedInputs inputs() {
    return StructureMembers.inputs(Engine.WALL, problem.element());
  }

  @Override
  protected StructureLine line() {
    return line;
  }

  @Override
  protected KeepOut keepOut() {
    return keepOut;
  }

  @Override
  protected Box declared() {
    return problem.bounds();
  }

  @Override
  protected TypeLayout lay() {
    Element wall = problem.element();
    // A stop can name the file of a default kit only: the Engine does not give the path a design
    // wrote.
    Optional<String> kitPath =
        wall.has(StructureMembers.KIT.name())
            ? Optional.empty()
            : Optional.of(StructureMembers.DEFAULT_KIT);
    var request =
        new TypeRequest(
            line,
            problem::lower,
            wall.kitOrDefault(StructureMembers.KIT),
            ground(),
            new TypeRoles(Engine.BODY, Engine.DECK, Engine.EDGE, Engine.LAMP),
            TypeSolver.deck(problem),
            choices(),
            kitPath);
    return TypeLayout.lay(type, request.keeping(keepOut));
  }

  @Override
  protected String summary(TypeLayout layout, List<Position> felled) {
    int stations = line.last() - line.first() + 1;
    return stations
        + " stations, faces back: "
        + type.facesBack()
        + ", holds water: "
        + type.holdsWater()
        + ".";
  }

  private Ground ground() {
    Element wall = problem.element();
    if (wall.has(Engine.TERRAIN.name())
        && Engine.TERRAIN.choices().get(wall.choice(Engine.TERRAIN.name())).equals("real")) {
      return new Terrain(before, NaturalGround.read(problem), problem.bounds());
    }
    long bed = problem.bounds().min().y();
    boolean given = wall.has(Engine.GROUND.name());
    return new StandIn(bed, given ? wall.integer(Engine.GROUND.name()) : bed);
  }

  private TypeRequest.Choices choices() {
    Element wall = problem.element();
    var none = TypeRequest.Choices.none();
    if (!wall.has(Engine.TOP.name())) {
      return none;
    }
    String top = Engine.TOP.choices().get(wall.choice(Engine.TOP.name()));
    return new TypeRequest.Choices(
        OptionalLong.empty(),
        Optional.of(top),
        none.topUp(),
        none.topHeight(),
        none.returns(),
        none.lining());
  }
}
