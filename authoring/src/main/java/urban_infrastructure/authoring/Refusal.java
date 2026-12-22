package urban_infrastructure.authoring;

import java.util.List;
import java.util.Optional;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.space.Box;

/// Why a structure cannot be solved, with the blocks concerned and, where one is at fault, the
/// member to change. A solver catches it and returns [#stopped()] in place of a solution. It has
/// the shape of Earthworks' `Refusal`, which the published 0.1.0 does not have.
///
/// A solver of another component gets one from [StructureLine] or [KeepOut], and returns it:
///
/// ```java
/// try {
///   StructureLine line = StructureLine.read(problem);
///   ...
/// } catch (Refusal refused) {
///   return refused.stopped();
/// }
/// ```
public final class Refusal extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private final transient Box box;
  private transient StopSubject subject;

  /// A refusal that names no member yet.
  ///
  /// @param reason why the solve stops, in words for the builder
  /// @param box the blocks concerned, both corners included
  Refusal(String reason, Box box) {
    super(reason);
    this.box = box;
  }

  /// Names the member to change.
  ///
  /// @param address the element and member, with the entry when one is at fault
  /// @return this refusal
  Refusal at(StopSubject address) {
    subject = address;
    return this;
  }

  /// The outcome of a solve that ends on this refusal: its reason, with one stop at its box and at
  /// the member it names, if any.
  public Stopped stopped() {
    var stop = new Stop(getMessage(), box, Optional.ofNullable(subject));
    return new Stopped(getMessage(), List.of(stop));
  }
}
