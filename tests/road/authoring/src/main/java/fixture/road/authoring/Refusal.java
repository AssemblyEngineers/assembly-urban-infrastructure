package fixture.road.authoring;

import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.space.Box;

/// Why a road cannot be solved: the reason in plain words, where it is, and the member at fault.
final class Refusal extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private final transient Stop stop;

  Refusal(String reason, Box box, StopSubject subject) {
    super(reason);
    stop = new Stop(reason, box, subject);
  }

  Stop stop() {
    return stop;
  }
}
