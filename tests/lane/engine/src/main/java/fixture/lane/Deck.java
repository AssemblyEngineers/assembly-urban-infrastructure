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

/// Lays the lane's deck where the solver found it, and a span for each cell of the stretch that
/// stands on nothing. The Engine refuses a plan in which no structure carries a span.
///
/// The solved file is a version byte, the 32 bytes of the lane's digest, the first and last station
/// of the stretch and the number of cells, and then for each cell its x, y and z and 1 where it
/// stands on nothing or 0. Each number is four bytes, the highest first. A lane that lies on the
/// ground all the way has -1 for both stations.
///
/// The separate support trial uses version 3. Between the lane's digest and the first station it
/// saves the 32 bytes each of the named type, the bridge kit, and the lower road when named.
/// Version 4 adds the neighbor's digest after these when the trial names a neighbor. The lane's own
/// digest covers which of those two it names.
final class Deck implements Lowerer {
  static final byte VERSION = 2;

  private static final int HEADER = 45;
  private static final int DIGEST = 32;
  private static final int CELL = 16;

  private final boolean trial;

  Deck(boolean trial) {
    this.trial = trial;
  }

  @Override
  public List<Form> lower(Element lane) throws LoweringRefusal {
    ByteBuffer saved;
    try {
      saved = lane.dataFile(Engine.SOLVED.name());
    } catch (IllegalStateException unsolved) {
      throw new LoweringRefusal("missing_solution");
    }
    byte version = trial ? Engine.trialVersion(lane) : VERSION;
    if (saved.remaining() < HEADER || saved.get() != version || !follows(saved, lane.digest())) {
      throw new LoweringRefusal("stale_solution");
    }
    if (trial && !inputs(lane, saved)) {
      throw new LoweringRefusal("stale_solution");
    }
    int first = word(saved);
    int last = word(saved);
    int cells = word(saved);
    if (saved.remaining() != cells * CELL) {
      throw new LoweringRefusal("stale_solution");
    }

    // The solve has checked the line, and the digest says that it is the line it checked.
    var forms = new ArrayList<Form>();
    var deck = Part.of(Engine.DECK, "deck", new BlockState("minecraft:stone_bricks", Map.of()));
    for (int i = 0; i < cells; i++) {
      var at = new Position(word(saved), word(saved), word(saved));
      var cell = new Box(at, at);
      forms.add(new Form.Solid(cell, deck));
      if (word(saved) == 1) {
        forms.add(new Form.Span(cell, "stations " + first + " to " + last));
      }
    }
    return forms;
  }

  /// A named element or the kit can change without changing the trial lane's own digest.
  private static boolean inputs(Element lane, ByteBuffer saved) {
    boolean crosses = lane.has(Engine.UNDER.name());
    boolean beside = lane.has(Engine.BESIDE.name());
    int extra = (2 + (crosses ? 1 : 0) + (beside ? 1 : 0)) * DIGEST;
    return saved.remaining() >= 12 + extra
        && follows(saved, lane.digestOf(Engine.OVER.name()))
        && follows(saved, lane.dataFileDigest(Engine.BRIDGE_KIT.name()))
        && (!crosses || follows(saved, lane.digestOf(Engine.UNDER.name())))
        && (!beside || follows(saved, lane.digestOf(Engine.BESIDE.name())));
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
