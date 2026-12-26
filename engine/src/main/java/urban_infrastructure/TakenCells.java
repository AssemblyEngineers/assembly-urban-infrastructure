package urban_infrastructure;

import java.util.TreeMap;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.read.Facet;
import org.assemblyengine.extension.api.report.Report;
import org.assemblyengine.extension.api.report.ReportContributor;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// What a structure's plan takes: the report of a kind that counts nothing else.
final class TakenCells implements ReportContributor {
  @Override
  public Report contribute(Element structure, Facet planned) {
    return contribute(structure, planned, planned);
  }

  @Override
  public Report contribute(Element structure, Facet planned, Facet replaced) {
    TreeMap<String, Report> report = new TreeMap<String, Report>();
    count(planned, replaced, report);
    return new Report.Obj(report);
  }

  /// Counts two things among the cells the plan writes for a structure: those that held something
  /// other than air, and those that held water and hold none after. A waterlogged block keeps the
  /// water of its cell, so that cell is not one of the second. A facet gives no way to walk its
  /// cells, so each cell of its bounds is asked for.
  static void count(Facet planned, Facet replaced, TreeMap<String, Report> report) {
    long removed = 0;
    long water = 0;
    if (!replaced.isEmpty()) {
      Box box = replaced.bounds();
      for (long x = box.min().x(); x <= box.max().x(); x++) {
        for (long z = box.min().z(); z <= box.max().z(); z++) {
          for (long y = box.min().y(); y <= box.max().y(); y++) {
            Position at = new Position(x, y, z);
            if (!replaced.sets(at)) {
              continue;
            }
            BlockState was = replaced.content(at);
            if (!air(was.block())) {
              removed++;
            }
            if (holdsWater(was) && !(planned.sets(at) && holdsWater(planned.content(at)))) {
              water++;
            }
          }
        }
      }
    }
    report.put("blocks_removed", new Report.Int(removed));
    report.put("water_replaced", new Report.Int(water));
  }

  private static boolean air(String block) {
    return block.equals("minecraft:air")
        || block.equals("minecraft:cave_air")
        || block.equals("minecraft:void_air");
  }

  /// Whether a block is water, a column or a plant that is always water, or waterlogged.
  private static boolean holdsWater(BlockState state) {
    String block = state.block();
    return block.equals("minecraft:water")
        || block.equals("minecraft:bubble_column")
        || block.equals("minecraft:kelp")
        || block.equals("minecraft:kelp_plant")
        || block.equals("minecraft:seagrass")
        || block.equals("minecraft:tall_seagrass")
        || state.property("waterlogged", "false").equals("true");
  }
}
