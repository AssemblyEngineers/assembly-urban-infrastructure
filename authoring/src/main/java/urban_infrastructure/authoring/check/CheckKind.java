package urban_infrastructure.authoring.check;

/// A kind of structure whose cells are checked, which picks the rows that run. A slice that adds a
/// kind adds it here and names it in the rows of the table that apply to it.
public enum CheckKind {
  BRIDGE,
  /// Parts placed one by one, with the runs between them.
  FIXTURES
}
