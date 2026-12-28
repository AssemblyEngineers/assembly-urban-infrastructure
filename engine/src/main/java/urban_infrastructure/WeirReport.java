package urban_infrastructure;

import java.util.TreeMap;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.read.Facet;
import org.assemblyengine.extension.api.report.Report;
import org.assemblyengine.extension.api.report.ReportContributor;

/// What a weir's plan takes, and the dam that it is the spillway of.
final class WeirReport implements ReportContributor {
  @Override
  public Report contribute(Element weir, Facet planned) {
    return contribute(weir, planned, planned);
  }

  @Override
  public Report contribute(Element weir, Facet planned, Facet replaced) {
    TreeMap<String, Report> report = new TreeMap<String, Report>();
    TakenCells.count(planned, replaced, report);
    if (weir.has(Weir.DAM.name())) {
      report.put("dam", new Report.Str(weir.element(Weir.DAM.name()).text()));
    }
    return new Report.Obj(report);
  }
}
