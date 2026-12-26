package fixture.lane;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Lowerer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// Lays the lane's deck, and a span for the stretch that the solver found standing on nothing. The
/// Engine refuses a plan in which no structure carries that span.
///
/// The solved file is a version byte, the 32 bytes of the lane's digest and the first and last
/// station of the stretch, each in four bytes, the highest first. A lane that lies on the ground
/// all the way has -1 for both.
final class Deck implements Lowerer {
  static final byte VERSION = 1;

  @Override
  public List<Form> lower(Element lane) throws LoweringRefusal {
    ByteBuffer saved;
    try {
      saved = lane.dataFile(Engine.SOLVED.name());
    } catch (IllegalStateException unsolved) {
      throw new LoweringRefusal("missing_solution");
    }
    if (saved.remaining() != 41 || saved.get() != VERSION || !follows(saved, lane.digest())) {
      throw new LoweringRefusal("stale_solution");
    }
    int first = word(saved);
    int last = word(saved);

    // The solve has checked the line, and the digest says that it is the line it checked.
    List<Position> line = lane.positions(Engine.LINE.name());
    Position start = line.get(0);
    long half = lane.integer(Engine.WIDTH.name()) / 2;
    var forms = new ArrayList<Form>();
    var deck = Part.of(Engine.DECK, "deck", new BlockState("minecraft:stone_bricks", Map.of()));
    forms.add(new Form.Solid(box(start, 0, line.get(1).x() - start.x(), half), deck));
    if (first >= 0) {
      forms.add(new Form.Span(box(start, first, last, half), "stations " + first + " to " + last));
    }
    return forms;
  }

  private static Box box(Position start, long first, long last, long half) {
    return new Box(
        new Position(start.x() + first, start.y(), start.z() - half),
        new Position(start.x() + last, start.y(), start.z() + half));
  }

  private static boolean follows(ByteBuffer saved, ByteBuffer digest) {
    while (digest.remaining() > 0) {
      if (saved.get() != digest.get()) {
        return false;
      }
    }
    return true;
  }

  /// Reads a signed integer of four bytes, the highest first. The loader lists no `getInt`.
  private static int word(ByteBuffer saved) {
    int word = 0;
    for (int i = 0; i < 4; i++) {
      word = (word << 8) | (saved.get() & 255);
    }
    return word;
  }
}
