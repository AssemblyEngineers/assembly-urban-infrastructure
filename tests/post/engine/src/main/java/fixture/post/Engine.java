package fixture.post;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.Component;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleDeclaration;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Lowerer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// Registers the fixture's one kind: a post whose height a solver saves and the lowerer reads back.
/// It exists so the offline tests can take a dependent of this component through solve and plan.
public final class Engine implements Component {
  private static final Name FEET = new Name("feet");
  private static final Name HEIGHT = new Name("height");
  private static final Name COLUMN = new Name("column");

  @Override
  public void register(Registry registry) {
    Role body =
        registry.role(new RoleDeclaration(new Name("post"), SpatialClass.BODY, Scope.UNSCOPED));
    registry.elementKind(
        new ElementKind(
            new Name("fixture_post"),
            List.of(
                new Member(FEET, Member.Type.POSITIONS),
                new Member(HEIGHT, Member.Type.INTEGER),
                Member.solvedDataFile(COLUMN)),
            List.of(),
            List.of(),
            new Posts(body)));
  }

  /// Raises a post on each foot, as tall as the saved solution says.
  private static final class Posts implements Lowerer {
    private static final int FORMAT = 1;

    private final Role body;

    Posts(Role body) {
      this.body = body;
    }

    @Override
    public List<Form> lower(Element post) throws LoweringRefusal {
      long height = savedHeight(post);
      var block = Material.block();
      var forms = new ArrayList<Form>();
      for (Position foot : post.positions(FEET)) {
        var top = new Position(foot.x(), foot.y() + height - 1, foot.z());
        forms.add(new Form.Solid(new Box(foot, top), Part.of(body, "post", block)));
      }
      return forms;
    }

    /// Reads format 1 of the `column` file: the format byte, then the height in one byte. The
    /// refusal words are the ones the Engine takes as a reason to run the solver.
    private static long savedHeight(Element post) throws LoweringRefusal {
      ByteBuffer saved;
      try {
        saved = post.dataFile(COLUMN);
      } catch (IllegalStateException unsolved) {
        throw new LoweringRefusal("missing_solution");
      }

      long height = post.integer(HEIGHT);
      if (saved.remaining() != 2 || saved.get(0) != FORMAT || saved.get(1) != height) {
        throw new LoweringRefusal("stale_solution");
      }
      return height;
    }
  }
}
