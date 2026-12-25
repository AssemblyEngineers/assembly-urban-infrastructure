package urban_infrastructure;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

final class StructureRolesTest {
  /// Every bridge is read with these roles, so no kind that reads them may add its own to them.
  @Test
  void theSharedRolesCannotBeChanged() {
    assertThrows(
        UnsupportedOperationException.class, () -> StructureRoles.ALL.add(StructureRoles.BODY));
  }
}
