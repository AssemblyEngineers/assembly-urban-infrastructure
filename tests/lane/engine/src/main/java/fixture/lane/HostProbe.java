package fixture.lane;

import java.nio.ByteBuffer;
import java.util.List;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Lowerer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;

/// A read-only probe. Version 1 saves the probe's digest, the host's digest and the UTF-8 list of
/// cells read by the solver. It never places a block of its own.
public final class HostProbe implements Lowerer {
  /// The version of the probe's saved data.
  public static final byte VERSION = 1;

  @Override
  public List<Form> lower(Element probe) throws LoweringRefusal {
    ByteBuffer saved;
    try {
      saved = probe.dataFile(Engine.SOLVED.name());
    } catch (IllegalStateException unsolved) {
      throw new LoweringRefusal("missing_solution");
    }
    if (saved.remaining() < 65
        || saved.get() != VERSION
        || !follows(saved, probe.digest())
        || !follows(saved, probe.digestOf(Engine.SOURCE.name()))) {
      throw new LoweringRefusal("stale_solution");
    }
    return List.of();
  }

  private static boolean follows(ByteBuffer saved, ByteBuffer digest) {
    while (digest.remaining() > 0) {
      if (saved.get() != digest.get()) {
        return false;
      }
    }
    return true;
  }
}
