package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertThrows;

import earthworks.authoring.Refusal;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.junit.jupiter.api.Test;

/// An element of the wrong kind named as a type: the member that the stop of [StructureType#read]
/// names. The Engine fails a solve whose stop names a member that the solved element does not have.
final class TypeKindStopTest {
  private static final String REASON =
      "The element std_quay, named as a type, is not a bridge_type.";

  @Test
  void namesTheTypeMemberThatNamesTheElement() {
    assertStop(Map.of("type", new Name("std_quay")), Optional.of(TestStructure.subject("type")));
  }

  @Test
  void namesNoMemberOfAnElementThatHasNoTypeMember() {
    assertStop(Map.of(), Optional.empty());
  }

  @Test
  void namesNoTypeMemberThatNamesAnotherElement() {
    assertStop(Map.of("type", new Name("std_bents")), Optional.empty());
  }

  private static void assertStop(Map<String, Object> members, Optional<StopSubject> subject) {
    var problem = TypeSite.problem(TypeLayoutTest.builtIn(), members);

    Refusal refusal =
        assertThrows(
            Refusal.class,
            () -> StructureType.read(problem, new Name("std_quay"), StructureType.Kind.BRIDGE));

    TestStructure.assertStop(refusal, REASON, TypeSite.BOUNDS, subject);
  }
}
