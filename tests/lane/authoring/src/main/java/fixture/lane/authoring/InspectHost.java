package fixture.lane.authoring;

import fixture.lane.Engine;
import fixture.lane.HostProbe;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Solver;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.HostSlots;
import urban_infrastructure.StructureMembers;

/// Read from an independent component. The fixture compares the actual positions, roles and block
/// states with the host's plan, including the cells that only the sweep produces.
final class InspectHost implements Solver {
  @Override
  public Outcome solve(Problem problem, Job job) {
    Element probe = problem.element();
    var host = problem.named(probe.element(Engine.SOURCE.name()));
    var roles =
        new ArrayList<>(
            List.of(
                Engine.BODY,
                Engine.DECK,
                Engine.EDGE,
                Engine.OVERLAY,
                Engine.FIXTURE,
                Engine.GROUND));
    if (!probe.has(Engine.OMIT_ENVELOPE.name()) || probe.choice(Engine.OMIT_ENVELOPE.name()) == 0) {
      roles.add(Engine.WATERWAY);
    }
    HostSlots slots;
    try {
      slots = HostSlots.read(host.dataFile(StructureMembers.SOLVED.name()), roles);
    } catch (LoweringRefusal refused) {
      throw new IllegalStateException("The fixture host could not be read.", refused);
    }
    roles.clear();
    var lowering = problem.lower(slots.forms());
    if (lowering instanceof LoweringRefused refused) {
      throw new IllegalStateException("Host lowering failed: " + refused.causes());
    }
    var cells = ((Lowered) lowering).cells();
    var report = new StringBuilder();
    new TreeMap<>(cells).forEach((at, cell) -> write(report, at, cell));
    for (Position at : slots.waterway()) {
      if (cells.containsKey(at)
          || slots.cells().stream().anyMatch(cell -> cell.at().equals(at) && cell.part() != null)) {
        throw new IllegalStateException("Open water also appears as a block at " + at);
      }
      report
          .append(at.x())
          .append(' ')
          .append(at.y())
          .append(' ')
          .append(at.z())
          .append(" waterway\n");
    }
    byte[] bytes = report.toString().getBytes(StandardCharsets.UTF_8);
    var data = ByteBuffer.allocate(65 + bytes.length);
    data.put(HostProbe.VERSION)
        .put(probe.digest())
        .put(probe.digestOf(Engine.SOURCE.name()))
        .put(bytes);
    String summary = cells.size() + " cells and " + slots.waterway().size() + " waterway cells.";
    return new Solution(
        Engine.SOLVED.name(), data.flip(), summary, List.of(), List.of(), List.of());
  }

  /// Save one lowered position, its role and its full state, including properties in name order.
  private static void write(StringBuilder report, Position at, LoweredCell cell) {
    var role = cell.part().orElseThrow().role();
    report
        .append(at.x())
        .append(' ')
        .append(at.y())
        .append(' ')
        .append(at.z())
        .append(' ')
        .append(role.name().text())
        .append(' ')
        .append(cell.state().block());
    new TreeMap<>(cell.state().properties())
        .forEach((key, value) -> report.append(' ').append(key).append('=').append(value));
    report.append('\n');
  }
}
