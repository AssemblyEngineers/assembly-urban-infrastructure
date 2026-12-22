package fixture.post.authoring;

import java.nio.ByteBuffer;
import java.util.List;
import org.assemblyengine.authoring.api.Authoring;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.SolverDeclaration;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;

/// Solves a fixture post by saving the height its design asks for. The answer is deliberately
/// trivial, so the offline test can state the saved bytes by hand.
public final class Posts implements Authoring {
  private static final byte FORMAT = 1;

  @Override
  public void register(AuthoringRegistry registry) {
    registry.solver(
        new SolverDeclaration(
            new Name("column"),
            List.of(new Name("fixture_post")),
            (problem, _) -> solve(problem.element())));
  }

  /// Writes format 1 of the `column` file: the format byte, then the height in one byte.
  private static Solution solve(Element post) {
    byte height = (byte) post.integer(new Name("height"));
    return new Solution(
        new Name("column"),
        ByteBuffer.wrap(new byte[] {FORMAT, height}),
        "Post height " + height,
        List.of());
  }
}
