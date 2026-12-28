package urban_infrastructure;

import java.util.ArrayList;
import java.util.TreeMap;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.read.Facet;
import org.assemblyengine.extension.api.report.Report;
import org.assemblyengine.extension.api.report.ReportContributor;

/// What a lock's plan takes, and, for a lock without gates of its own, that they are open.
final class LockReport implements ReportContributor {
  @Override
  public Report contribute(Element lock, Facet planned) {
    return contribute(lock, planned, planned);
  }

  @Override
  public Report contribute(Element lock, Facet planned, Facet replaced) {
    TreeMap<String, Report> report = new TreeMap<String, Report>();
    TakenCells.count(planned, replaced, report);
    // A lock that is taken out has no gates to speak of.
    if (StructureMembers.removed(lock)) {
      return new Report.Obj(report);
    }
    boolean open = lock.has(Lock.GATES.name()) && lock.choice(Lock.GATES.name()) == 1;
    report.put("gates", new Report.Str(open ? "none" : "solid"));
    if (open) {
      ArrayList<Report> slots = new ArrayList<Report>();
      slots.add(new Report.Str(Lock.UPPER_GATE.text()));
      slots.add(new Report.Str(Lock.LOWER_GATE.text()));
      report.put("gate_slots", new Report.Arr(slots));
      report.put(
          "warning",
          new Report.Str(
              "The lock's own gates are left out. Where no part fills a gate slot, that gate is"
                  + " open and the upper water will run toward the lower."));
    }
    return new Report.Obj(report);
  }
}
