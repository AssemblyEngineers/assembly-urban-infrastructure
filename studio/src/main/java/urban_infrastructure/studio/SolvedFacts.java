package urban_infrastructure.studio;

/// What was read of a structure's last solve.
///
/// @param element the structure's element
/// @param drawing what the solve drew, or null for a kind that draws nothing
/// @param records its kit, its line and its supports
record SolvedFacts(String element, Drawing drawing, SolvedRecords records) {}
