/// The check of a solved structure's finished cells, which reads what the Engine lowers and the
/// snapshot, and nothing of how a solver got there. It is the component's guard against its own
/// solvers: a solver calls [urban_infrastructure.authoring.check.StructureCheck#run] on every
/// solve, and writes its solved file only when the report has no failure.
///
/// Nothing here reads a layout class. `component.json` exports this package beside
/// `urban_infrastructure.authoring`.
package urban_infrastructure.authoring.check;
